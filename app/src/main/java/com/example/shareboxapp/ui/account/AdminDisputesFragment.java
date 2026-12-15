package com.example.shareboxapp.ui.account;

import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.View;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import androidx.appcompat.app.AlertDialog;
import androidx.lifecycle.ViewModelProvider;
import com.example.shareboxapp.R;
import com.example.shareboxapp.data.supabase.api.ApiFailure;
import com.example.shareboxapp.data.supabase.api.ArbitrationApi;
import com.example.shareboxapp.data.supabase.api.ArbitrationApi.Case;
import com.example.shareboxapp.ui.Page;
import com.example.shareboxapp.ui.SupabaseSessionViewModel;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.List;
import static com.example.shareboxapp.data.Models.money;

public final class AdminDisputesFragment extends Page {
    private List<Case> cases;
    private boolean loading, submitting, denied;
    private AlertDialog details, confirmation, photo;
    private int generation;

    public AdminDisputesFragment() { super(R.layout.screen_admin_disputes); }

    private SupabaseSessionViewModel session() {
        return new ViewModelProvider(requireActivity()).get(SupabaseSessionViewModel.class);
    }

    @Override public void onStart() {
        super.onStart();
        load();
    }

    private boolean authorized() {
        return frame != null && vm.state.profile.isAdmin && session().isAdmin();
    }

    private void load() {
        if (!authorized() || submitting) return;
        int request = ++generation;
        loading = true;
        refresh();
        session().loadData(vm.sessionUid(),ArbitrationApi::list,(rows,error) -> {
            if (request != generation || !authorized()) return;
            loading = false;
            denied = error instanceof ApiFailure && ((ApiFailure)error).status == 403;
            cases = error == null ? rows : null;
            if (denied) dismissDialogs();
            refresh();
        });
    }

    @Override protected void render() {
        header();
        if (!authorized() || denied) {
            dismissDialogs();
            add(frame.content,body(getString(R.string.sb_admin_denied)),12);
            return;
        }
        if (loading || submitting) {
            add(frame.content,meta(getString(R.string.sb_live_loading)),12);
            return;
        }
        add(frame.above,button(getString(cases == null ? R.string.sb_live_retry : R.string.sb_admin_refresh),
                false,this::load),6);
        if (cases == null) return;
        int filter = memory.getInt("filter");
        chips(frame.above,new String[]{getString(R.string.sb_admin_open),getString(R.string.sb_admin_closed)},
                filter,i->{ memory.putInt("filter",i); refresh(); });
        List<Case> visible = new ArrayList<>();
        for (Case item : cases) if (item.open == (filter==0)) visible.add(item);
        if (visible.isEmpty()) add(frame.content,body(getString(R.string.sb_admin_empty)),12);
        else pageList(visible,1,this::card);
    }

    private View card(Case item) {
        LinearLayout box = panel();
        JSONObject row = item.data;
        add(box,title(row.optString("title")),0);
        add(box,body(row.optString("reason")),6);
        add(box,meta(getString(R.string.sb_admin_total,money(item.deposit))),6);
        add(box,button(getString(item.open ? R.string.sb_admin_decision : R.string.sb_admin_closed),
                item.open,()->inspect(item)),10);
        return box;
    }

    private void inspect(Case item) {
        if (!authorized() || submitting) return;
        JSONObject row = item.data;
        ScrollView scroll = new ScrollView(requireContext());
        LinearLayout box = col();
        box.setPadding(dp(20),dp(8),dp(20),dp(16));
        scroll.addView(box);
        add(box,meta(getString(R.string.sb_admin_case,row.optString("transaction_id"),
                row.optString("start_date"),row.optString("end_date"),money(row.optLong("rental_fee")),money(item.deposit))),0);
        party(box,row,true);
        party(box,row,false);
        add(box,title(getString(R.string.sb_admin_decision)),16);
        if (item.open) form(box,item);
        else {
            add(box,body(split(row.optLong("refund"),row.optLong("deduction"))),8);
            add(box,body(row.optString("resolution")),6);
            add(box,meta(row.optString("resolved_at")),6);
        }
        details = new AlertDialog.Builder(requireContext()).setTitle(row.optString("title")).setView(scroll)
                .setNegativeButton(android.R.string.cancel,null).show();
    }

    private void party(LinearLayout parent, JSONObject row, boolean owner) {
        String who = row.optString(owner ? "owner_id":"requester_id");
        String name = row.optString(owner ? "owner_name":"requester_name");
        LinearLayout box = panel();
        add(box,text(getString(R.string.sb_admin_party,getString(owner ? R.string.sb_admin_owner :
                R.string.sb_admin_guest),name),15,R.color.sb_accent,true),0);
        boolean present = who.equals(row.optString("opened_by"));
        if (present) add(box,body(getString(R.string.sb_admin_claim,row.optString("reason"),row.optString("description"))),6);
        JSONArray evidence = row.optJSONArray("evidence");
        for (int i=0; evidence != null && i<evidence.length(); i++) {
            JSONObject e = evidence.optJSONObject(i);
            if (e == null || !who.equals(e.optString("submitted_by"))) continue;
            if (!e.isNull("description")) {
                add(box,body(e.optString("description")),6);
                present = true;
            }
            if (!e.isNull("storage_path")) {
                present = true;
                add(box,button(getString(R.string.sb_admin_evidence),false,()->image(e.optString("storage_path"))),8);
            }
        }
        if (!present) add(box,meta(getString(R.string.sb_admin_no_claim)),6);
        add(parent,box,10);
    }

    private void image(String path) {
        AlertDialog origin = details;
        session().loadData(vm.sessionUid(),token -> ArbitrationApi.image(token,path),(bitmap,error)->{
            if (!authorized() || !isResumed() || details != origin || !origin.isShowing()) return;
            if (bitmap == null) { shortNote(getString(R.string.sb_admin_image_failed)); return; }
            ImageView view = new ImageView(requireContext());
            view.setAdjustViewBounds(true);
            view.setContentDescription(getString(R.string.sb_admin_evidence));
            view.setImageBitmap(bitmap);
            photo = new AlertDialog.Builder(requireContext()).setView(view).setPositiveButton(android.R.string.ok,null).show();
        });
    }

    private String split(long refund,long deduction) {
        return getString(R.string.sb_admin_split,money(refund),money(deduction));
    }

    private void form(LinearLayout box,Case item) {
        long total = item.deposit;
        add(box,body(getString(R.string.sb_admin_total,money(total))),8);
        EditText refund = field(box,getString(R.string.sb_admin_refund),"",Long.toString(total),InputType.TYPE_CLASS_NUMBER,1);
        EditText deduction = field(box,getString(R.string.sb_admin_deduction),"",Long.toString(0),InputType.TYPE_CLASS_NUMBER,1);
        EditText reason = field(box,getString(R.string.sb_admin_reason),"","",
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE,3);
        TextView submit = button(getString(R.string.sb_admin_confirm),true,()->{
            if (!authorized() || submitting) return;
            String note = reason.getText().toString().trim();
            if (note.isEmpty() || note.length()>2000) {
                reason.setError(getString(R.string.sb_admin_required)); return;
            }
            long value = parse(refund);
            if (value<0 || value>total || parse(deduction)!=total-value) return;
            confirmation = new AlertDialog.Builder(requireContext()).setTitle(R.string.sb_admin_decision)
                    .setMessage(getString(R.string.sb_admin_warning,split(value,total-value),note))
                    .setNegativeButton(android.R.string.cancel,null)
                    .setPositiveButton(R.string.sb_admin_confirm,(d,w)->resolve(item,value,note)).show();
        });
        class Balance implements TextWatcher {
            boolean busy;
            public void beforeTextChanged(CharSequence s,int start,int count,int after) {}
            public void onTextChanged(CharSequence s,int start,int before,int count) {}
            public void afterTextChanged(Editable s) {
                if (busy) return;
                busy = true;
                EditText input = s == refund.getText() ? refund : deduction;
                EditText other = input == refund ? deduction : refund;
                long amount = parse(input);
                boolean valid = amount>=0 && amount<=total;
                input.setError(valid ? null : getString(R.string.sb_admin_invalid,money(total)));
                other.setError(null);
                other.setText(valid ? Long.toString(total-amount) : "");
                submit.setEnabled(valid);
                busy = false;
            }
        }
        Balance watcher = new Balance();
        refund.addTextChangedListener(watcher);
        deduction.addTextChangedListener(watcher);
        add(box,submit,12);
    }

    private long parse(EditText input) {
        try { return Long.parseLong(input.getText().toString()); }
        catch (NumberFormatException invalid) { return -1; }
    }

    private void resolve(Case item,long refund,String note) {
        if (submitting || !authorized()) return;
        submitting = true;
        dismissDialogs();
        refresh();
        session().loadData(vm.sessionUid(),token -> ArbitrationApi.resolve(token,item,refund,note),(ok,error)->{
            submitting = false;
            if (!authorized()) return;
            if (Boolean.TRUE.equals(ok)) {
                memory.putInt("filter",1);
                shortNote(getString(R.string.sb_admin_done));
            } else {
                int status = error instanceof ApiFailure ? ((ApiFailure)error).status : 0;
                shortNote(getString(status==403 ? R.string.sb_admin_denied :
                        status==409 ? R.string.sb_admin_conflict : R.string.sb_admin_failed));
            }
            load();
        });
    }

    private void dismissDialogs() {
        if (photo != null) photo.dismiss();
        if (confirmation != null) confirmation.dismiss();
        if (details != null) details.dismiss();
        photo = confirmation = details = null;
    }

    @Override public void onDestroyView() {
        ++generation;
        dismissDialogs();
        cases = null;
        super.onDestroyView();
    }
}
