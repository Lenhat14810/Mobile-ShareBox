package com.example.shareboxapp.ui.messaging;

import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.example.shareboxapp.R;
import com.example.shareboxapp.ui.VoiceInputController;
import com.example.shareboxapp.data.supabase.SupabaseDataRepository.Recommendation;
import com.example.shareboxapp.databinding.ComponentComposerBinding;
import com.example.shareboxapp.ui.ShareBoxViewModel;
import java.util.ArrayList;
import java.util.List;
import static com.example.shareboxapp.data.Models.*;

public final class AiChatFragment extends ConversationPage {
    private enum Row { LOADING }
    private boolean observed;
    private ComponentComposerBinding composer;

    private final VoiceInputController voice = new VoiceInputController(this);

    public AiChatFragment(){super(R.layout.screen_ai_chat);}

    @Override protected void render(){
        header(getString(R.string.sb_smart_title));

        TextView introduction = meta(getString(R.string.sb_ai_intro));
        introduction.setBackground(shape(color(R.color.sb_tint), 12));
        introduction.setPadding(dp(12), dp(8), dp(12), dp(8));
        add(frame.above, introduction, 6);

        composer = ComponentComposerBinding.inflate(getLayoutInflater(), frame.footer, false);
        EditText input = composer.messageInput;
        input.setHint(R.string.sb_assistant_message_hint);
        input.setText(memory.getString("assistantDraft", ""));
        input.addTextChangedListener(new TextWatcher(){
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after){}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count){
                memory.putString("assistantDraft", s.toString());
            }
            @Override public void afterTextChanged(Editable value){}
        });
        input.setOnEditorActionListener((view, action, event) -> {
            if(action != EditorInfo.IME_ACTION_SEND) return false;
            submit();
            return true;
        });
        voice.attachAssistant(composer.getRoot(), query -> {
            if (state.assistantBusy) {
                shortNote(getString(R.string.voice_wait));
            } else if (query.codePointCount(0, query.length()) > ShareBoxViewModel.MAX_ASSISTANT_MESSAGE_LENGTH) {
                shortNote(getString(R.string.sb_ai_message_too_long, ShareBoxViewModel.MAX_ASSISTANT_MESSAGE_LENGTH));
            } else if (!vm.ask(query)) {
                shortNote(getString(R.string.voice_wait));
            }
        });
        composer.sendMessage.setOnClickListener(view -> submit());
        String area = state.profile.area;
        String region = area == null || area.trim().isEmpty() ? getString(R.string.sb_smart_choose_area)
                : getString(R.string.sb_smart_area,area);
        String[] prompts = {getString(R.string.sb_smart_available),getString(R.string.sb_smart_budget),region};
        chips(frame.footer,prompts,-1,index -> {
            if (state.assistantBusy) return;
            if (index == 0) {
                vm.availableNow();
                return;
            }
            String prompt = index == 2 && (area == null || area.trim().isEmpty())
                    ? getString(R.string.sb_smart_area_draft) : prompts[index];
            if (input.length() > 0) input.append(" ");
            input.append(prompt);
            input.requestFocus();
            input.setSelection(input.length());
        });
        add(frame.footer, composer.getRoot(), 2);

        if(!observed){
            observed = true;
            vm.assistantUpdates().observe(getViewLifecycleOwner(), ignored -> messages());
        }else{
            messages();
        }
    }

    private void submit(){
        EditText input = composer.messageInput;
        String message = value(input);
        if(message.codePointCount(0, message.length()) > ShareBoxViewModel.MAX_ASSISTANT_MESSAGE_LENGTH){
            input.setError(getString(R.string.sb_ai_message_too_long, ShareBoxViewModel.MAX_ASSISTANT_MESSAGE_LENGTH));
            return;
        }
        if(vm.ask(message)) input.setText("");
    }

    private void sendQuickPrompt(String prompt){
        if(state.assistantBusy) return;
        if(vm.ask(prompt) && composer != null){
            composer.messageInput.setText("");
        }
    }

    private void messages(){
        if(frame == null) return;
        state = vm.state;
        composer.sendMessage.setEnabled(!state.assistantBusy);

        List<Object> rows = new ArrayList<>();
        for(Message message : state.assistant){
            rows.add(message);
            rows.addAll(vm.recommendations(message));
        }
        if(rows.isEmpty()){
            rows.add(Message.text(getString(R.string.sb_ai_example), false, ""));
            rows.add("QUICK_PROMPTS");
        }
        if(state.assistantBusy) rows.add(Row.LOADING);
        if(vm.assistantError() != 0) rows.add(vm.assistantError());

        pageList(rows, 1, row -> {
            if(row==Row.LOADING) return typingBubble();
            if(row instanceof Message) return bubble((Message) row);
            if("QUICK_PROMPTS".equals(row)) return quickPromptsCard();
            if(row instanceof Recommendation) return recommendationCard((Recommendation) row);

            LinearLayout error = panel();
            add(error, body(getString((Integer) row)), 0);
            if(vm.canRetryAssistant()) add(error, button(getString(R.string.sb_ai_retry), false, vm::retryAssistant), 6);
            return error;
        });
        if(!state.assistant.isEmpty()) scrollLatest(rows.size());
    }

    private View quickPromptsCard(){
        LinearLayout card = panel();
        card.setPadding(dp(12), dp(10), dp(12), dp(10));
        add(card, text(getString(R.string.sb_smart_suggest), 14, R.color.sb_ink, true), 0);
        add(card, meta(getString(R.string.sb_smart_ask)), 4);

        for(String prompt : new String[]{getString(R.string.sb_smart_camera),
                getString(R.string.sb_smart_camp),getString(R.string.sb_smart_tools)}){
            TextView chip = text(prompt, 13, R.color.sb_accent, true);
            chip.setMinHeight(dp(48));
            chip.setBackground(shape(color(R.color.sb_tint), 14));
            chip.setPadding(dp(12), dp(10), dp(12), dp(10));
            click(chip, 0, dp(16), () -> sendQuickPrompt(prompt));
            add(card, chip, 8);
        }
        return card;
    }

    private View recommendationCard(Recommendation item){
        Product product = item.product;
        LinearLayout card = panel();
        card.setPadding(dp(12), dp(10), dp(12), dp(10));

        TextView badge = text(getString(R.string.sb_ai_card_title), 11, R.color.sb_accent, true);
        badge.setBackground(shape(color(R.color.sb_tint), 12));
        badge.setPadding(dp(8), dp(3), dp(8), dp(3));
        card.addView(badge, new LinearLayout.LayoutParams(-2, -2));

        String subtitle = product.location.isEmpty() ? product.price() : getString(R.string.sb_smart_subtitle,product.price(),product.location);
        add(card, productSummary(product, subtitle), 8);
        boolean today = item.checkedDay.equals(java.time.LocalDate.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh")));
        boolean free = today && item.availability == Recommendation.Availability.FREE;
        int label = free ? R.string.sb_smart_free
                : today && item.availability == Recommendation.Availability.BUSY
                ? R.string.sb_smart_busy : R.string.sb_smart_unknown;
        String schedule = getString(label);
        if (free && item.from != null) {
            java.time.format.DateTimeFormatter fmt = java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy", java.util.Locale.ROOT);
            schedule = getString(R.string.voice_dates, item.from.format(fmt), item.through.format(fmt));
        }
        add(card,text(schedule,13,free ? R.color.sb_success : R.color.sb_muted,true),6);

        if(item.reason != null && !item.reason.isEmpty()){
            TextView reason = meta(item.reason);
            reason.setBackground(shape(color(R.color.sb_tint), 10));
            reason.setPadding(dp(10), dp(6), dp(10), dp(6));
            add(card, reason, 8);
        }

        TextView openBtn = button(getString(R.string.sb_ai_card_open), true, () -> openRecommendationItem(item));
        openBtn.setMinHeight(dp(48));
        add(card, openBtn, 8);

        click(card, R.drawable.sb_card, () -> openRecommendationItem(item));
        return card;
    }

    private void openRecommendationItem(Recommendation item){
        View origin = getView();
        vm.openRecommendation(item, id -> {
            if(origin != null && getView() == origin) open(R.id.product, id);
        }, () -> {
            if(origin != null && getView() == origin) shortNote(getString(R.string.sb_ai_listing_unavailable));
        });
    }

    @Override public void onDestroyView(){
        observed = false;
        composer = null;
        super.onDestroyView();
    }
}   