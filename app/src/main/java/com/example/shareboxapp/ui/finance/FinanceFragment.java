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
            default: return entry.title;
        }
    }

    @Override protected void render(){
        header();
        int period=memory.getInt("period");
        chips(frame.content,new String[]{"Tháng này","Quý này","Năm nay"},period,i->{memory.putInt("period",i);refresh();});
        LocalDate today=LocalDate.now();
        LocalDate start=period==0?today.withDayOfMonth(1):period==1
                ?LocalDate.of(today.getYear(),(today.getMonthValue()-1)/3*3+1,1):today.withDayOfYear(1);
        List<Entry> rows=state.entries.stream().filter(e->!e.date.isBefore(start)).collect(Collectors.toList());
        add(frame.content,title("Lịch sử"),15);
        if(rows.isEmpty())empty(frame.content,"▣","Chưa có dữ liệu","Lịch sử sẽ xuất hiện khi có giao dịch phù hợp.","",null);
        else embedded(frame.content,rows,1,this::entryRow);
        add(frame.content,meta("ShareBox không giữ hay chuyển tiền."),10);
    }
    private View entryRow(Entry e){
        LinearLayout card=panel(),row=row();
        LinearLayout text=col();
        add(text,body(ledgerTitle(e)),0);
        add(text,meta(date(e.date)),4);
        weight(row,text);
        row.addView(text((e.amount>=0?"+":"")+money(e.amount),13,e.amount>=0?R.color.sb_success:R.color.sb_warning,true));
        add(card,row,0);return card;
    }
}
