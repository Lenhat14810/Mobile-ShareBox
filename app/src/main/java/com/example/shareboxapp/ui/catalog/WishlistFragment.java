package com.example.shareboxapp.ui.catalog;

import android.widget.*;
import com.example.shareboxapp.R;
import com.example.shareboxapp.ui.Page;
import java.util.*;
import java.util.stream.Collectors;
import static com.example.shareboxapp.data.Models.*;

public final class WishlistFragment extends Page {
    public WishlistFragment(){super(R.layout.screen_wishlist);}
    @Override protected void render(){
        header();
        List<Product> items=state.favorites.stream().map(state::product).filter(p->p!=null&&p.status!=Status.REMOVED).collect(Collectors.toList());
        frame.header.addView(meta(items.size()+" sản phẩm"));
        if(items.isEmpty())empty(frame.content,"♡","Chưa có sản phẩm yêu thích",
                "Nhấn vào biểu tượng trái tim trên sản phẩm để lưu lại và xem sau.","Khám phá sản phẩm",()->host.openTab(R.id.explore));
        else pageList(items,2,p->productCard(p,true,true,this::refresh));
    }
}
