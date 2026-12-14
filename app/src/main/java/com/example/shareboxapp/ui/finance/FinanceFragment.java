package com.example.shareboxapp.ui.finance;

import android.view.View;
import android.widget.*;
import com.example.shareboxapp.R;
import com.example.shareboxapp.ui.Page;
import java.time.LocalDate;
import java.util.*;
import java.util.stream.Collectors;
import static com.example.shareboxapp.data.Models.*;

public final class FinanceFragment extends Page {
    public FinanceFragment(){super(R.layout.screen_finance);}
    @Override public void onStart() {
        super.onStart();
        history = null;
        vm.refreshFinance();
    }

    private String ledgerTitle(Entry entry) {
        switch (entry.sourceType) {
            case "RENTAL_INCOME": return getString(R.string.sb_pay_income);
            case "RENTAL_EXPENSE": return getString(R.string.sb_pay_expense);
            case "DEPOSIT_HELD": return getString(R.string.sb_pay_held);
            case "DEPOSIT_PAID": return getString(R.string.sb_pay_paid);
            case "DEPOSIT_REFUND_PAID":
            case "DEPOSIT_REFUND_RECEIVED": return getString(R.string.sb_pay_refund);
            case "DEPOSIT_DEDUCTION_RECEIVED":
            case "DEPOSIT_DEDUCTION_PAID": return getString(R.string.sb_pay_deduction);
            case "RENTAL_REFUND_PAID":
            case "RENTAL_REFUND_RECEIVED": return getString(R.string.sb_cash_rental_refund);
            default: return getString(R.string.sb_cash_adjust);
        }
    }

    private List<Entry> history;
    private boolean fetching, failed;

    private void metric(LinearLayout parent, int label, long amount) {
        LinearLayout line = row();
        weight(line, body(getString(label)));
        weight(line, text(money(amount), 15, R.color.sb_ink, true));
        add(parent, line, 10);
    }

    private void loadHistory() {
        fetching = true;
        failed = false;
        vm.financeHistory(result -> {
            fetching = false;
            failed = result == null;
            history = result;
            if (frame != null) refresh();
        });
    }

    @Override protected void render(){
        header();
        LinearLayout box = frame.content;
        FinanceSummary summary = vm.financeSummary;
        if (vm.financeFailed || failed) {
            add(box,button(getString(R.string.sb_live_retry),false,()->{
                if (vm.financeFailed) vm.refreshFinance();
                if (failed) loadHistory();
                refresh();
            }),8);
            return;
        }
        if (summary == null) {
            add(box,meta(getString(R.string.sb_live_loading)),8);
            return;
        }
        LinearLayout totals = panel();
        add(totals,title(getString(R.string.sb_cashflow)),0);
        metric(totals,R.string.sb_cash_net,summary.revenue);
        metric(totals,R.string.sb_cash_held,summary.held);
        metric(totals,R.string.sb_cash_due,summary.incoming);
        metric(totals,R.string.sb_cash_refund,summary.refunds);
        add(totals,meta(getString(R.string.sb_cash_info)),10);
        add(box,totals,10);
        add(box,title(getString(R.string.sb_cash_history)),15);
        int period = memory.getInt("period");
        chips(box,new String[]{getString(R.string.sb_cash_recent),getString(R.string.sb_cash_month),
                getString(R.string.sb_cash_quarter),getString(R.string.sb_cash_year)},period,i->{
            memory.putInt("period",i);
            refresh();
        });
        List<Entry> rows = summary.recent;
        if (period != 0) {
            if (history == null) {
                if (!fetching) loadHistory();
                add(box,meta(getString(R.string.sb_live_loading)),8);
                return;
            }
            LocalDate today=LocalDate.now();
            LocalDate start=period==1?today.withDayOfMonth(1):period==2
                    ?LocalDate.of(today.getYear(),(today.getMonthValue()-1)/3*3+1,1):today.withDayOfYear(1);
            rows=history.stream().filter(e->!e.date.isBefore(start)).collect(Collectors.toList());
        }
        if(rows.isEmpty()) add(box,meta(getString(R.string.sb_cash_empty)),12);
        else embedded(box,rows,1,this::entryRow);
        add(box,meta(getString(R.string.sb_cash_external)),10);
    }
    private View entryRow(Entry e){
        LinearLayout card=panel(),row=row();
        LinearLayout text=col();
        add(text,body(ledgerTitle(e)),0);
        add(text,meta(date(e.date)),4);
        weight(row,text);
        row.addView(tag(getString(e.amount>=0 ? R.string.sb_cash_credit : R.string.sb_cash_debit,
                money(Math.abs(e.amount))),e.amount>=0 ? R.color.sb_success : R.color.sb_warning));
        add(card,row,0);return card;
    }
}
