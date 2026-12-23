package com.example.shareboxapp.ui.controllers;

import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import com.example.shareboxapp.R;
import com.example.shareboxapp.data.Models.Message;
import com.example.shareboxapp.data.Models.State;
import com.example.shareboxapp.data.supabase.SupabaseDataRepository;
import com.example.shareboxapp.data.supabase.SupabaseDataRepository.Catalog;
import com.example.shareboxapp.data.supabase.SupabaseDataRepository.Recommendation;
import com.example.shareboxapp.data.supabase.api.ApiFailure;
import com.example.shareboxapp.ui.ShareBoxViewModel;
import com.example.shareboxapp.ui.SupabaseSessionViewModel;
import org.json.JSONObject;
import java.io.InterruptedIOException;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.IntConsumer;
import java.util.function.Supplier;

public final class AssistantController {
    private final MutableLiveData<Integer> updates = new MutableLiveData<>(0);
    private final Map<Message, List<Recommendation>> recommendations = new HashMap<>();
    private final Supplier<State> stateSupplier;
    private final Supplier<Catalog> catalogSupplier;

    private SupabaseSessionViewModel auth;
    private SupabaseDataRepository data;
    private String sessionUid;

    private List<Recommendation> latestMatches = Collections.emptyList();
    private final java.util.Deque<Map<String,String>> history = new java.util.ArrayDeque<>();
    private JSONObject criteria = new JSONObject();
    private String retryPrompt;
    private int errorRes;
    private boolean openingRecommendation;

    public AssistantController(Supplier<State> stateSupplier, Supplier<Catalog> catalogSupplier) {
        this.stateSupplier = stateSupplier;
        this.catalogSupplier = catalogSupplier;
    }

    public void bindSession(SupabaseSessionViewModel auth, SupabaseDataRepository data, String sessionUid) {
        this.auth = auth;
        this.data = data;
        this.sessionUid = sessionUid;
    }

    public void reset() {
        recommendations.clear();
        history.clear();
        latestMatches = Collections.emptyList();
        criteria = new JSONObject();
        retryPrompt = null;
        errorRes = 0;
        openingRecommendation = false;
        notifyChanged();
    }

    public LiveData<Integer> updates() { return updates; }
    public List<Recommendation> recommendations(Message reply) {
        return recommendations.getOrDefault(reply, Collections.emptyList());
    }
    public boolean canRetry() { return retryPrompt != null && !stateSupplier.get().assistantBusy; }
    public int error() { return errorRes; }

    private void notifyChanged() {
        Integer current = updates.getValue();
        updates.setValue((current == null ? 0 : current) + 1);
    }

    public boolean askCatalog(String input) {
        if (stateSupplier.get().assistantBusy) return false;
        var previousHistory = new java.util.ArrayDeque<>(history);
        history.clear();
        JSONObject previous = criteria;
        criteria = new JSONObject();
        if (ask(input)) return true;
        history.addAll(previousHistory);
        criteria = previous;
        return false;
    }

    public boolean ask(String input) {
        String question = input.trim();
        State state = stateSupplier.get();
        if (question.isEmpty() || state.assistantBusy
                || question.codePointCount(0, question.length()) > ShareBoxViewModel.MAX_ASSISTANT_MESSAGE_LENGTH) {
            return false;
        }
        if (data == null || auth == null) return false;
        if (!question.equals(retryPrompt)) {
            state.assistant.add(Message.text(question, true, ShareBoxViewModel.clock()));
        }
        requestRecommendations(question);
        return true;
    }

    public void retry() {
        if (data != null && canRetry()) requestRecommendations(retryPrompt);
    }

    private void remember(String role, String text) {
        Map<String,String> entry = new HashMap<>();
        entry.put("role", role);
        entry.put("text", text);
        history.addLast(entry);
        while (history.size() > 8) history.removeFirst();
    }

    private void requestRecommendations(String question) {
        SupabaseDataRepository source = data;
        String uid = sessionUid;
        JSONObject currentCriteria = criteria;
        var context = new org.json.JSONArray(history);
        State state = stateSupplier.get();
        retryPrompt = null;
        errorRes = 0;
        state.assistantBusy = true;
        notifyChanged();

        auth.loadData(uid, token -> source.recommend(token, uid, question, currentCriteria, context), (result, error) -> {
            if (source != data) return;
            state.assistantBusy = false;
            if (error == null) {
                criteria = result.criteria;
                Message reply = Message.text(
                    result.reply.isEmpty() ? auth.getApplication().getString(assistantResult(result.status)) : result.reply, false, ShareBoxViewModel.clock());
                remember("user", question);
                remember("assistant", reply.text);
                state.assistant.add(reply);
                latestMatches = result.matches;
                recommendations.put(reply, result.matches);
            } else {
                retryPrompt = question;
                errorRes = assistantFailure(error);
            }
            notifyChanged();
        });
    }

    public void availableNow() {
        State state = stateSupplier.get();
        Catalog catalog = catalogSupplier.get();
        if (data == null || auth == null || state.assistantBusy) return;
        java.util.Set<String> candidates = new java.util.LinkedHashSet<>();
        if (!latestMatches.isEmpty()) {
            for (Recommendation item : latestMatches) candidates.add(item.remoteId);
        } else if (catalog != null && criteria.length() == 0) {
            // Bound gallery and calendar reads for an unfiltered first prompt.
            for (var product : state.products) {
                String remote = catalog.productIds.get(product.id);
                if (remote != null && !product.own && product.status == com.example.shareboxapp.data.Models.Status.ACTIVE)
                    candidates.add(remote);
                if (candidates.size() == 6) break;
            }
        }
        SupabaseDataRepository source = data;
        String uid = sessionUid;
        state.assistant.add(Message.text(auth.getApplication().getString(R.string.sb_smart_when),true,ShareBoxViewModel.clock()));
        state.assistantBusy = true;
        errorRes = 0;
        retryPrompt = null;
        notifyChanged();
        auth.loadData(uid, token -> source.availableNow(token,uid,candidates), (items,error) -> {
            if (source != data) return;
            state.assistantBusy = false;
            if (error != null) errorRes = assistantFailure(error);
            else {
                int label = items.isEmpty() ? R.string.sb_smart_none : R.string.sb_ai_matches;
                Message reply = Message.text(auth.getApplication().getString(label),false,ShareBoxViewModel.clock());
                state.assistant.add(reply);
                remember("user", auth.getApplication().getString(R.string.sb_smart_when));
                remember("assistant", reply.text);
                recommendations.put(reply,items);
            }
            notifyChanged();
        });
    }

    public void openRecommendation(Recommendation item, IntConsumer opened, Runnable unavailable) {
        if (data == null || auth == null || openingRecommendation) return;
        openingRecommendation = true;
        SupabaseDataRepository source = data;
        String uid = sessionUid;
        State state = stateSupplier.get();
        auth.loadData(uid, token -> source.recommendedProduct(token, uid, item.remoteId), (product, error) -> {
            if (source != data) return;
            openingRecommendation = false;
            if (error != null || product == null) { unavailable.run(); return; }
            int position = state.products.indexOf(state.product(product.id));
            if (position >= 0) state.products.set(position, product);
            else state.products.add(product);
            Catalog catalog = catalogSupplier.get();
            if (catalog != null) catalog.productIds.put(product.id, item.remoteId);
            opened.accept(product.id);
        });
    }

    private static int assistantResult(String status) {
        switch (status) {
            case "matches": return R.string.sb_ai_matches;
            case "empty": return R.string.sb_ai_no_matches;
            case "scan_limited": return R.string.sb_ai_scan_limited;
            case "clarify_product": return R.string.sb_ai_clarify_product;
            case "clarify_budget": return R.string.sb_ai_clarify_budget;
            case "unsupported_intent": return R.string.sb_ai_unsupported_intent;
            case "unsupported_request": return R.string.sb_ai_unsupported_request;
            default: return R.string.sb_ai_error;
        }
    }

    private static int assistantFailure(Exception error) {
        if (error instanceof ApiFailure) {
            ApiFailure failure = (ApiFailure) error;
            if (failure.rateLimited()) return R.string.sb_ai_rate_limited;
            if (failure.status == 404 || "ai_not_configured".equals(failure.code)) return R.string.sb_ai_unavailable;
            if (failure.status == 504) return R.string.sb_ai_timeout;
        }
        if (error instanceof InterruptedIOException) return R.string.sb_ai_timeout;
        if (error instanceof java.net.UnknownHostException || error instanceof java.net.SocketException)
            return R.string.sb_ai_offline;
        return R.string.sb_ai_error;
    }
}