package com.example.shareboxapp.ui.listing;

import android.view.View;
import android.widget.*;
import com.example.shareboxapp.R;
import com.example.shareboxapp.ui.Page;
import java.util.*;
import java.util.stream.Collectors;
import static com.example.shareboxapp.data.Models.*;

public final class MyListingsFragment extends Page {
    public MyListingsFragment(){super(R.layout.screen_my_products);}
    @Override protected void render(){
        header();frame.header.addView(icon(R.drawable.sb_ic_plus,"Đăng tin mới",()->open(R.id.create_product)));
        int selected=memory.getInt("filter");
        List<Product> own=state.products.stream().filter(p->p.own).collect(Collectors.toList());
        String[] labels={"Tất cả "+own.size(),"Đang hiển thị","Đã ẩn","Đã gỡ"};
        for(Status s:Status.values())labels[s.ordinal()+1]+=" "+own.stream().filter(p->p.status==s).count();
        frame.above.setPadding(dp(16),0,dp(16),dp(5));
        chips(frame.above,labels,selected,i->{memory.putInt("filter",i);refresh();});
        List<Product> rows=own.stream().filter(p->selected==0||p.status.ordinal()+1==selected).collect(Collectors.toList());
        if(rows.isEmpty())empty(frame.content,"◇","Không có tin nào","Các tin ở trạng thái này sẽ hiển thị tại đây.","",null);
        else pageList(rows,1,this::card);
    }
    private View card(Product p){
        LinearLayout card=panel();
        LinearLayout top=row();
        weight(top,tag(p.status.label,p.status==Status.ACTIVE?R.color.sb_success:R.color.sb_muted));
        if(p.recent())top.addView(tag("NEW",R.color.sb_accent));
        if(p.hot()){ImageView hot=new ImageView(requireContext());hot.setImageResource(R.drawable.hot_art);hot.setContentDescription("HOT");top.addView(hot,new LinearLayout.LayoutParams(dp(38),dp(38)));}
        add(card,top,0);
        add(card,productSummary(p,p.price()+(p.note.isEmpty()?"":" · "+p.note)),7);
        if(p.status==Status.REMOVED){card.setAlpha(.65f);return card;}
        LinearLayout action=row();
        weight(action,button("✎  Sửa",false,()->open(R.id.create_product,p.id)));
        weight(action,button(p.status==Status.ACTIVE?"Ẩn tin":"Hiện tin",false,()->{
            updateStatus(p.status(p.status==Status.ACTIVE?Status.HIDDEN:Status.ACTIVE),p.status==Status.ACTIVE?"Đã ẩn tin":"Đã hiện tin");
        }));
        TextView delete=button("×",false,()->confirm("Gỡ tin?","Tin sẽ biến mất khỏi Khám phá.","Gỡ tin",()->{
            updateStatus(p.status(Status.REMOVED),"Đã gỡ tin");
        }));
        delete.setTextColor(color(R.color.sb_error));delete.setContentDescription("Xóa tin");
        delete.setMinWidth(getResources().getDimensionPixelSize(R.dimen.sb_touch_target));
        action.addView(delete);
        int gap = getResources().getDimensionPixelSize(R.dimen.sb_listing_action_gap);
        for (int i = 1; i < action.getChildCount(); i++) {
            ((LinearLayout.LayoutParams) action.getChildAt(i).getLayoutParams()).setMarginStart(gap);
        }
        add(card,action,9);return card;
    }
    private void updateStatus(Product p,String success){
        var requestFrame=frame;
        vm.saveLiveListing(p,null,null,true,null,error->{
            if(frame==requestFrame)shortNote(error==0?success:getString(error));
        });
    }
}
