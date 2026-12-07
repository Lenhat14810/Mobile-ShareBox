package com.example.shareboxapp.ui.transactions;

import android.widget.*;
import com.example.shareboxapp.R;
import com.example.shareboxapp.data.supabase.SupabaseDataRepository.Rental;
import com.example.shareboxapp.ui.Page;
import java.util.*;
import static com.example.shareboxapp.data.Models.*;

abstract class TransactionPage extends Page {
    TransactionPage(int layout){super(layout);}
    void liveSummary(LinearLayout card,Rental rental){
        Product listing=state.product(rental.productId);
        if(listing!=null)add(card,productSummary(listing,rental.owner?"Bạn cho thuê":"Bạn thuê"),0);
        else add(card,body(rental.owner?"Bạn cho thuê":"Bạn thuê"),0);
        details(card,"Trạng thái",rental.status);
        details(card,"Ngày nhận",date(rental.start));
        details(card,"Ngày trả",date(rental.end));
        details(card,"Phí thuê",money(rental.fee));
        details(card,"Tiền cọc",money(rental.deposit));
    }
    void liveDetail(boolean payment){
        Rental rental=vm.liveRentals.get(itemId());
        if(rental==null){missing("Không tìm thấy giao dịch");return;}
        header();
        LinearLayout summary=panel();
        liveSummary(summary,rental);
        add(frame.content,summary,5);
        if(payment){
            note(frame.content,EXTERNAL_PAYMENT,R.color.sb_warning);
            for(var obligation:rental.obligations){
                LinearLayout card=panel();
                details(card,obligation.type,money(obligation.amount));
                details(card,obligation.payable?"Bạn thanh toán":"Bạn nhận",obligation.status);
                add(frame.content,card,8);
            }
        }else{
            add(frame.content,button("Xem thanh toán",false,()->open(R.id.payment,rental.id)),8);
        }
        note(frame.content,getString(R.string.sb_live_operation_unavailable),R.color.sb_muted);
    }
}
