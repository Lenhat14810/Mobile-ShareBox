package com.example.shareboxapp.ui.transactions;

import android.widget.*;
import com.example.shareboxapp.R;
import com.example.shareboxapp.data.supabase.SupabaseDataRepository.Rental;
import java.util.*;
import java.util.stream.Collectors;
import static com.example.shareboxapp.data.Models.*;

public final class TransactionsFragment extends TransactionPage {
    public TransactionsFragment(){super(R.layout.screen_transactions);}
    @Override public void onStart(){
        super.onStart();
        vm.refreshRentals();
    }

    @Override protected void render(){
        header();frame.header.addView(icon(R.drawable.sb_ic_finance,"Tài chính",()->open(R.id.finance)));
        int filter=memory.getInt("filter");
        String[] labels={"Tất cả","Chờ xác nhận","Đang diễn ra","Hoàn tất","Đã hủy"};
        List<Rental> visible=vm.liveRentals.values().stream().filter(row->liveMatches(row,filter)).collect(Collectors.toList());
        for(int i=0;i<labels.length;i++){
            int tab=i;
            labels[i]+=" "+vm.liveRentals.values().stream().filter(row->liveMatches(row,tab)).count();
        }
        statusFilters(frame.above,labels,filter,i->{memory.putInt("filter",i);refresh();});
        if(visible.isEmpty())empty(frame.content,"◇","Chưa có giao dịch","Giao dịch sẽ xuất hiện tại đây.","",null);
        else pageList(visible,1,rental->{
            LinearLayout card=panel();
            liveSummary(card,rental);
            click(card,R.drawable.sb_card,()->open(R.id.tx_detail,rental.id));
            return card;
        });
    }
    private boolean liveMatches(Rental row,int tab){
        if(tab==0)return true;
        switch(row.status){
            case "PENDING": return tab==1;
            case "COMPLETED": return tab==3;
            case "CANCELLED":
            case "EXPIRED":
            case "REJECTED": return tab==4;
            default: return tab==2;
        }
    }
}
