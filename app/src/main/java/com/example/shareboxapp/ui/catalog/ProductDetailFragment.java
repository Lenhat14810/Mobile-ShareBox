package com.example.shareboxapp.ui.catalog;

import android.view.Gravity;
import android.widget.*;
import com.example.shareboxapp.R;
import com.example.shareboxapp.ui.Page;
import com.example.shareboxapp.ui.RatingView;
import java.util.*;
import static com.example.shareboxapp.data.Models.*;

public final class ProductDetailFragment extends Page {
    public ProductDetailFragment(){super(R.layout.screen_product);}
    @Override protected void render(){
        Product p=product();
        if(p==null||p.status==Status.REMOVED){missing("Không tìm thấy sản phẩm");return;}
        gallery(p);
        LinearLayout box=frame.content;
        LinearLayout badge=row();
        if(p.hot()){
            ImageView hot=new ImageView(requireContext());hot.setImageResource(R.drawable.hot_art);hot.setContentDescription("HOT");
            badge.addView(hot,new LinearLayout.LayoutParams(dp(50),dp(45)));
        }
        if(p.recent())badge.addView(tag("NEW",R.color.sb_accent));
        badge.addView(tag(p.condition,R.color.sb_muted));add(box,badge,0);
        add(box,text(p.name,23,R.color.sb_ink,true),10);
        add(box,text(p.price(),25,p.rate==0?R.color.sb_success:R.color.sb_accent,true),8);
        add(box,meta("⌖  "+p.location+"  ·  "+p.category),9);
        add(box,RatingView.create(this,OptionalDouble.empty()),7);
        add(box,meta("◇  Số lượng: "+p.quantity),7);
        LinearLayout deposit=panel();
        add(deposit,title(p.deposit==0?"Không cần đặt cọc":"Tiền đặt cọc "+money(p.deposit)),0);
        add(deposit,meta("Tách riêng khỏi phí thuê, hoàn lại khi trả đồ nguyên vẹn"),5);
        add(box,deposit,14);
        add(box,title("Mô tả"),15);add(box,meta(p.description.isEmpty()?"Chưa cập nhật":p.description),6);
        LinearLayout owner=panel();
        add(owner,productSummary(p,p.owner),0);
        add(box,owner,14);
        add(box,meta("Bạn có thể thương lượng qua chat trước khi gửi yêu cầu chính thức."),10);
        if(!p.own)footer(getString(R.string.sb_chat_product_owner),true,()->openChat(p));
        footer("Yêu cầu giao dịch",false,()->shortNote(getString(R.string.sb_live_operation_unavailable)));
    }
    private void gallery(Product p){
        FrameLayout frameImage=new FrameLayout(requireContext());frameImage.setBackgroundColor(artBg(p.art));
        int count=pictureCount(p);
        int shown=memory.getInt("picture")%count;
        ImageView art=image(p.art,p.images.isEmpty()?null:p.images.get(shown),true);
        FrameLayout.LayoutParams picture=new FrameLayout.LayoutParams(-1,-1);picture.setMargins(dp(40),dp(28),dp(40),dp(20));frameImage.addView(art,picture);
        FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(dp(48),dp(48),Gravity.TOP|Gravity.START);lp.setMargins(dp(12),dp(10),dp(12),0);
        frameImage.addView(icon(R.drawable.sb_ic_back,"Quay lại",this::back),lp);
        LinearLayout menu=row();
        ImageButton heart=icon(R.drawable.sb_ic_heart,"Yêu thích",()->{});
        bindFavorite(heart,p,null);
        menu.addView(heart);
        FrameLayout.LayoutParams right=new FrameLayout.LayoutParams(-2,-2,Gravity.TOP|Gravity.END);right.setMargins(0,dp(10),dp(12),0);
        frameImage.addView(menu,right);
        if(count>1){
            FrameLayout.LayoutParams left=new FrameLayout.LayoutParams(dp(48),dp(48),Gravity.START|Gravity.CENTER_VERTICAL);
            FrameLayout.LayoutParams next=new FrameLayout.LayoutParams(dp(48),dp(48),Gravity.END|Gravity.CENTER_VERTICAL);
            frameImage.addView(button("‹",false,()->changeImage(shown-1,count)),left);
            frameImage.addView(button("›",false,()->changeImage(shown+1,count)),next);
            TextView dots=meta("");StringBuilder s=new StringBuilder();
            for(int i=0;i<count;i++)s.append(i==shown?"━ ":"• ");
            dots.setText(s.toString());dots.setTextColor(color(R.color.sb_accent));
            FrameLayout.LayoutParams dotsLp=new FrameLayout.LayoutParams(-2,-2,Gravity.BOTTOM|Gravity.CENTER_HORIZONTAL);
            dotsLp.bottomMargin=dp(12);frameImage.addView(dots,dotsLp);
        }
        frame.above.addView(frameImage,new LinearLayout.LayoutParams(-1,dp(Math.min(298,getResources().getConfiguration().screenHeightDp/3))));
    }
    private void changeImage(int image,int count){memory.putInt("picture",Math.floorMod(image,count));refresh();}
}
