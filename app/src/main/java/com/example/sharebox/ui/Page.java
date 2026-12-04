package com.example.shareboxapp.ui;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.ImageDecoder;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.*;
import android.view.inputmethod.InputMethodManager;
import android.widget.*;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.widget.AppCompatEditText;
import androidx.core.content.ContextCompat;
import androidx.core.view.ViewCompat;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.Observer;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import com.example.shareboxapp.MainActivity;
import com.example.shareboxapp.R;
import com.example.shareboxapp.databinding.CardProductBinding;
import com.example.shareboxapp.databinding.ComponentFieldBinding;
import com.example.shareboxapp.databinding.ComponentGradientBannerBinding;
import com.example.shareboxapp.databinding.ComponentPanelBinding;
import com.example.shareboxapp.databinding.ScreenFrameBinding;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.io.InputStream;
import com.example.shareboxapp.data.SupabaseClient;
import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import java.util.function.Function;
import static com.example.shareboxapp.data.Models.*;

public abstract class Page extends Fragment {
    private static final ExecutorService IMAGES=Executors.newFixedThreadPool(2);
    private static final int[] CAMERA_GALLERY={
            R.drawable.camera_art,R.drawable.camera_chat,R.drawable.camera_welcome,R.drawable.hero_camera
    };
    protected ScreenFrameBinding frame;
    protected MainActivity host;
    protected ShareBoxViewModel vm;
    protected State state;
    protected final Bundle memory=new Bundle();
    protected static final int WHITE=0xffffffff;
    protected static final int PINK=0xffea5578;

    private final int layout;
    protected Page(int layout){super(layout);this.layout=layout;}
    @Override public final void onViewCreated(@NonNull View view,@Nullable Bundle saved) {
        super.onViewCreated(view,saved);
        frame=ScreenFrameBinding.bind(view.findViewById(R.id.screen_frame));
        host=(MainActivity)requireActivity();
        vm=host.model;state=vm.state;
        if(saved!=null && saved.getBundle("inputs")!=null)memory.putAll(saved.getBundle("inputs"));
        render();
        if(!ShareBoxViewModel.demo() && cloudScreen()){
            vm.cloudChanges().observe(getViewLifecycleOwner(),revision->refresh());
            vm.cloudFeedback().observe(getViewLifecycleOwner(),message->{
                if(message!=null){shortNote(getString(message));vm.clearFeedback();}
            });
        }
        if(!ShareBoxViewModel.demo()&&layout==R.layout.screen_chat)vm.openLiveChat(itemId());
    }
    private boolean cloudScreen(){
        return layout==R.layout.screen_home||layout==R.layout.screen_explore||layout==R.layout.screen_product
                ||layout==R.layout.screen_wishlist||layout==R.layout.screen_my_products
                ||layout==R.layout.screen_notifications||layout==R.layout.screen_finance||layout==R.layout.screen_profile
                ||layout==R.layout.screen_chat||layout==R.layout.screen_chats||layout==R.layout.screen_transactions
                ||layout==R.layout.screen_tx_detail||layout==R.layout.screen_payment;
    }
    protected abstract void render();
    protected void refresh(){
        if(frame==null)return;
        state=vm.state;
        int top=frame.scroll.getScrollY();
        frame.header.removeAllViews();frame.header.setVisibility(View.GONE);
        frame.above.removeAllViews();frame.content.removeAllViews();frame.footer.removeAllViews();
        frame.scroll.setVisibility(View.VISIBLE);frame.items.setVisibility(View.GONE);frame.items.setAdapter(null);
        render();
        if(!ShareBoxViewModel.demo() && cloudScreen()){
            if(vm.loading())add(frame.above,meta(getString(R.string.sb_live_loading)),8);
            else if(vm.loadFailed())add(frame.above,button(getString(R.string.sb_live_retry),false,vm::reload),8);
        }
        frame.scroll.post(()->{if(frame!=null)frame.scroll.scrollTo(0,top);});
    }
    @Override public void onSaveInstanceState(@NonNull Bundle out){out.putBundle("inputs",memory);super.onSaveInstanceState(out);}
    @Override public void onDestroyView(){
        if(!ShareBoxViewModel.demo()&&layout==R.layout.screen_chat)vm.closeLiveChat(itemId());
        frame=null;super.onDestroyView();
    }
    protected int dp(float n){return Math.round(n*getResources().getDisplayMetrics().density);}
    protected int color(int res){return ContextCompat.getColor(requireContext(),res);}
    protected Bundle args(){return getArguments()==null?Bundle.EMPTY:getArguments();}
    protected int itemId(){return args().getInt("id",0);}
    protected Product product(){return state.product(itemId());}
    protected Transaction transaction(){return state.transaction(itemId());}
    protected void open(int route){host.open(route,null);}
    protected void open(int route,int id){Bundle b=new Bundle();b.putInt("id",id);host.open(route,b);}
    protected void openRequest(Product p,LocalDate start,int days){
        if(!ShareBoxViewModel.demo()){shortNote(getString(R.string.sb_live_operation_unavailable));return;}
        if(vm.blocked(p)){shortNote("Bạn không thể gửi yêu cầu cho người dùng này.");return;}
        vm.chat(p);
        Bundle b=new Bundle();b.putInt("id",p.id);b.putLong("start",start.toEpochDay());b.putInt("days",days);
        host.open(R.id.tx_request,b);
    }
    protected void openChat(Product p){
        if(!ShareBoxViewModel.demo()){
            List<Conversation> existing=state.chats.values().stream().filter(c->c.productId==p.id).collect(java.util.stream.Collectors.toList());
            if(existing.size()==1)open(R.id.chat,existing.get(0).id);
            else if(existing.size()>1)host.openTab(R.id.chats);
            else shortNote(getString(R.string.sb_live_operation_unavailable));
            return;
        }
        Conversation c=vm.chat(p);c.unread=0;vm.changed();open(R.id.chat,p.id);
    }
    protected void back(){if(!host.back())host.openTab(R.id.home);}
    protected String screenTitle(){
        TextView title=requireView().findViewById(R.id.title_config);
        return title==null?"":title.getText().toString();
    }
    protected void header(){header(screenTitle());}
    protected TextView header(String title) {
        LinearLayout row=frame.header;
        row.setVisibility(View.VISIBLE);
        row.addView(icon(R.drawable.sb_ic_back,"Quay lại",this::back));
        TextView label=text(title,20,R.color.sb_ink,true);
        LinearLayout.LayoutParams width=new LinearLayout.LayoutParams(0,-2,1);
        width.leftMargin=dp(8);
        row.addView(label,width);
        return label;
    }
    protected LinearLayout col(){LinearLayout l=new LinearLayout(requireContext());l.setOrientation(LinearLayout.VERTICAL);return l;}
    protected LinearLayout row(){LinearLayout l=new LinearLayout(requireContext());l.setGravity(Gravity.CENTER_VERTICAL);return l;}
    protected void add(LinearLayout l,View v,int top){
        LinearLayout.LayoutParams params=new LinearLayout.LayoutParams(l.getOrientation()==LinearLayout.VERTICAL?-1:-2,-2);
        params.topMargin=dp(top);l.addView(v,params);
    }
    protected void weight(LinearLayout row,View view){row.addView(view,new LinearLayout.LayoutParams(0,-2,1));}
    protected TextView text(CharSequence s,float size,int tone,boolean bold){
        TextView t=new TextView(requireContext());
        t.setText(s);t.setTextSize(size);t.setTextColor(color(tone));t.setIncludeFontPadding(false);
        t.setLineSpacing(dp(2),1f);
        if(bold)t.setTypeface(Typeface.create("sans-serif",Typeface.BOLD));
        return t;
    }
    protected TextView title(String s){return text(s,18,R.color.sb_ink,true);}
    protected TextView body(String s){return text(s,14,R.color.sb_ink,false);}
    protected TextView meta(String s){return text(s,12,R.color.sb_muted,false);}
    protected TextView tag(String s,int tone){
        TextView t=text(s,12,tone,true);t.setPadding(dp(9),dp(5),dp(9),dp(5));t.setBackgroundResource(R.drawable.sb_tint);return t;
    }
    protected TextView button(String s,boolean primary,Runnable run){
        TextView t=text(s,14,primary?R.color.sb_paper:R.color.sb_ink,true);
        if(primary)t.setTextColor(WHITE);
        t.setMinHeight(dp(48));t.setGravity(Gravity.CENTER);
        t.setPadding(dp(13),dp(8),dp(13),dp(8));
        click(t,primary?R.drawable.sb_blue:R.drawable.sb_card,run);
        return t;
    }
    protected TextView textAction(String label,Runnable action){
        TextView link=text(label,14,R.color.sb_accent,true);
        link.setGravity(Gravity.CENTER);
        link.setMinHeight(dp(48));
        click(link,0,action);
        link.setPaddingRelative(dp(8),0,dp(8),0);
        return link;
    }
    protected ImageButton icon(int asset,String label,Runnable run){
        return icon(asset,label,true,run);
    }
    protected ImageButton icon(int asset,String label,boolean framed,Runnable run){
        ImageButton b=new ImageButton(requireContext());
        b.setImageResource(asset);b.setImageTintList(ColorStateList.valueOf(color(R.color.sb_ink)));
        b.setLayoutParams(new LinearLayout.LayoutParams(dp(48),dp(48)));
        b.setPadding(dp(12),dp(12),dp(12),dp(12));b.setScaleType(ImageView.ScaleType.FIT_CENTER);b.setContentDescription(label);
        click(b,framed?R.drawable.sb_card:0,run);
        return b;
    }
    protected void click(View target,int background,Runnable action){
        click(target,background,dp(14),action);
    }
    protected void click(View target,int background,float cornerRadius,Runnable action){
        GradientDrawable mask=shape(WHITE,0);
        mask.setCornerRadius(cornerRadius);
        target.setBackground(new RippleDrawable(ColorStateList.valueOf(0x24265de6),
                background==0?null:ContextCompat.getDrawable(requireContext(),background),mask));
        target.setClickable(true);target.setFocusable(true);
        target.setOnClickListener(v->action.run());
    }
    protected GradientDrawable shape(int color,int radius){
        GradientDrawable g=new GradientDrawable();g.setColor(color);g.setCornerRadius(dp(radius));return g;
    }
    protected LinearLayout panel(){
        LinearLayout p=ComponentPanelBinding.inflate(getLayoutInflater()).getRoot();p.setElevation(dp(2));return p;
    }
    protected void details(LinearLayout p,String label,String value){
        LinearLayout line=row();TextView name=meta(label);weight(line,name);
        TextView amount=text(value,14,R.color.sb_ink,true);amount.setGravity(Gravity.END);line.addView(amount);
        add(p,line,8);
    }
    protected void space(LinearLayout p,int height){
        View v=new View(requireContext());p.addView(v,new LinearLayout.LayoutParams(1,dp(height)));
    }
    protected void note(LinearLayout p,String message,int tone){
        TextView t=text(message,13,tone,false);t.setBackgroundResource(R.drawable.sb_tint);
        t.setPadding(dp(12),dp(10),dp(12),dp(10));add(p,t,10);
    }
    protected void footer(String s,boolean primary,Runnable click){
        frame.footer.setPadding(dp(16),dp(3),dp(16),dp(8));add(frame.footer,button(s,primary,click),5);
    }
    protected void banner(LinearLayout p,String heading,String title,String subtitle) {
        ComponentGradientBannerBinding card=ComponentGradientBannerBinding.inflate(getLayoutInflater(),p,false);
        card.kicker.setText(heading);
        card.headline.setText(title);
        card.subtitle.setText(subtitle);
        card.subtitle.setVisibility(subtitle.isEmpty()?View.GONE:View.VISIBLE);
        add(p,card.getRoot(),6);
    }
    protected void chips(LinearLayout parent,String[] options,int current,Consumer<Integer> choose){
        HorizontalScrollView scroll=chipScroll(options,current,choose);
        add(parent,scroll,8);
        LinearLayout row=(LinearLayout)scroll.getChildAt(0);
        if(current>2)scroll.post(()->{if(current<row.getChildCount())scroll.smoothScrollTo(row.getChildAt(current).getLeft(),0);});
    }
    protected void statusFilters(LinearLayout parent,String[] options,int current,Consumer<Integer> choose){
        HorizontalScrollView scroll=chipScroll(options,current,choose);
        LinearLayout row=(LinearLayout)scroll.getChildAt(0);
        add(parent,scroll,8);
        View selected=row.getChildAt(current);
        if(selected!=null){
            selected.setSelected(true);
            scroll.post(()->{
                if(selected.getRight()>scroll.getWidth())
                    scroll.scrollTo(selected.getRight()-scroll.getWidth(),0);
            });
        }
    }
    private HorizontalScrollView chipScroll(String[] options,int current,Consumer<Integer> choose){
        HorizontalScrollView scroll=new HorizontalScrollView(requireContext());
        scroll.setHorizontalScrollBarEnabled(false);
        LinearLayout row=row();
        for(int i=0;i<options.length;i++){
            final int n=i;
            TextView t=chip(options[i],i==current,()->choose.accept(n));
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-2,-2);
            lp.setMarginEnd(dp(8));
            row.addView(t,lp);
        }
        scroll.addView(row);
        return scroll;
    }
    protected void equalWidthOptions(LinearLayout parent,int available,int gapDp,TextView... options){
        int width=0,gap=dp(gapDp);
        for(TextView option:options){
            int label=(int)Math.ceil(option.getPaint().measureText(option.getText().toString()));
            width=Math.max(width,Math.max(option.getMinWidth(),
                    label+option.getPaddingStart()+option.getPaddingEnd()));
        }
        width=Math.min(available,width);
        int columns=options.length;
        while(columns>1&&columns*width+(columns-1)*gap>available)columns=(columns+1)/2;
        LinearLayout group=null;
        for(int i=0;i<options.length;i++){
            if(i%columns==0){
                group=row();
                add(parent,group,6);
            }
            LinearLayout.LayoutParams size=new LinearLayout.LayoutParams(width,-2);
            if(i%columns!=0)size.setMarginStart(gap);
            group.addView(options[i],size);
        }
    }
    protected TextView chip(String label,boolean selected,Runnable choice){
        TextView chip=button(label,selected,choice);
        chip.setTextSize(13);
        chip.setBackground(new RippleDrawable(ColorStateList.valueOf(0x20265de6),
                shape(color(selected?R.color.sb_blue:R.color.sb_paper),28),shape(WHITE,28)));
        return chip;
    }
    protected AppCompatEditText field(LinearLayout p,String title,String hint,String value,int type,int lines){
        ComponentFieldBinding field=ComponentFieldBinding.inflate(getLayoutInflater(),p,false);
        field.fieldTitle.setText(title);
        field.fieldTitle.setVisibility(title.isEmpty()?View.GONE:View.VISIBLE);
        field.fieldInput.setInputType(type);
        field.fieldInput.setSingleLine(lines==1);
        field.fieldInput.setMinLines(lines);
        if(lines>1)field.fieldInput.setGravity(Gravity.TOP);
        field.fieldInput.setHint(hint);
        field.fieldInput.setText(value);
        add(p,field.getRoot(),12);
        return field.fieldInput;
    }
    protected LinearLayout searchBar(LinearLayout parent,String hint,String initial,Consumer<String> change,Consumer<String> enter) {
        LinearLayout box=row();
        box.setBackgroundResource(R.drawable.sb_card);
        AppCompatEditText input=new AppCompatEditText(requireContext());
        input.setSingleLine(true);
        input.setTextSize(14);
        input.setMinHeight(dp(50));
        input.setMinWidth(0);
        input.setPaddingRelative(dp(2),dp(8),dp(2),dp(8));
        input.setBackgroundColor(0x00000000);
        input.setHint(hint);
        input.setTextColor(color(R.color.sb_ink));
        input.setHintTextColor(color(R.color.sb_muted));
        input.setText(initial);
        input.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);
        ImageButton lens=icon(R.drawable.sb_ic_search,"Tìm kiếm",()->{});
        click(lens,0,()->{
            if(enter!=null)enter.accept(value(input));
            else if(input.requestFocus()){
                InputMethodManager manager=requireContext().getSystemService(InputMethodManager.class);
                if(manager!=null)manager.showSoftInput(input,InputMethodManager.SHOW_IMPLICIT);
            }
        });
        box.addView(lens);
        weight(box,input);
        ImageButton clear=icon(R.drawable.sb_ic_close,"Xóa tìm kiếm",()->{});
        click(clear,0,()->input.setText(""));
        clear.setVisibility(initial.isEmpty()?View.INVISIBLE:View.VISIBLE);
        box.addView(clear);
        watch(input,value->{
            clear.setVisibility(value.isEmpty()?View.INVISIBLE:View.VISIBLE);
            change.accept(value);
        });
        input.setOnEditorActionListener((v,action,event)->{
            if(action==android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH){
                if(enter!=null)enter.accept(value(input));keyboardHide(input);return true;
            }
            return false;
        });
        add(parent,box,4);
        return box;
    }
    protected void watch(EditText input,Consumer<String> callback){
        input.addTextChangedListener(new TextWatcher(){
            @Override public void beforeTextChanged(CharSequence s,int start,int count,int after){}
            @Override public void onTextChanged(CharSequence s,int start,int before,int count){callback.accept(s.toString());}
            @Override public void afterTextChanged(Editable s){}
        });
    }
    protected String value(EditText e){return e.getText()==null?"":e.getText().toString().trim();}
    protected long number(EditText e){
        try{return Long.parseLong(value(e));}catch(NumberFormatException e1){return 0;}
    }
    protected void keyboardHide(View input){
        InputMethodManager manager=(InputMethodManager)requireContext().getSystemService(Context.INPUT_METHOD_SERVICE);
        if(manager!=null)manager.hideSoftInputFromWindow(input.getWindowToken(),0);
    }
    protected void empty(LinearLayout p,String glyph,String title,String message,String action,Runnable run){
        LinearLayout group=col();group.setGravity(Gravity.CENTER);group.setPadding(dp(12),dp(36),dp(12),dp(20));
        TextView icon=text(glyph,28,R.color.sb_accent,true);icon.setGravity(Gravity.CENTER);icon.setBackground(shape(color(R.color.sb_tint),100));
        group.addView(icon,new LinearLayout.LayoutParams(dp(76),dp(76)));
        TextView h=title(title);h.setGravity(Gravity.CENTER);add(group,h,14);
        TextView desc=meta(message);desc.setGravity(Gravity.CENTER);add(group,desc,8);
        if(run!=null)add(group,button(action,true,run),13);
        add(p,group,8);
    }
    protected void confirm(String title,String detail,String action,Runnable run){
        new AlertDialog.Builder(requireContext()).setTitle(title).setMessage(detail).setNegativeButton("Hủy",null)
                .setPositiveButton(action,(dialog,n)->run.run()).show();
    }
    protected void choose(String title,String[] options,Consumer<Integer> action){
        new AlertDialog.Builder(requireContext()).setTitle(title).setItems(options,(d,n)->action.accept(n))
                .setNegativeButton("Đóng",null).show();
    }
    protected void shortNote(String text){Toast.makeText(requireContext(),text,Toast.LENGTH_SHORT).show();}
    protected TextView avatar(String initials){
        TextView v=text(initials,18,R.color.sb_accent,true);v.setGravity(Gravity.CENTER);
        v.setBackground(shape(color(R.color.sb_tint),100));v.setLayoutParams(new LinearLayout.LayoutParams(dp(48),dp(48)));return v;
    }
    protected int artId(Art a){
        switch(a){
            case DRILL:return R.drawable.drill_art;case LAPTOP:return R.drawable.laptop_art;case CHAIR:return R.drawable.chair_art;
            case SPEAKER:return R.drawable.speaker_art;case BOOK:return R.drawable.book_art;case BIKE:return R.drawable.sb_ic_explore;
            default:return R.drawable.camera_art;
        }
    }
    protected int artBg(Art a){
        switch(a){
            case DRILL:return 0xffe2f4ec;case LAPTOP:return 0xffdbe5fc;case SPEAKER:return 0xffe9eefe;
            case CHAIR:case BIKE:return 0xffe7ebf6;default:return 0xfffef1db;
        }
    }
    protected ImageView image(Art a,String uri,boolean large){
        ImageView image=new ImageView(requireContext());
        int padding=dp(large?25:8);image.setPadding(padding,padding,padding,padding);image.setBackground(shape(artBg(a),12));
        image.setScaleType(ImageView.ScaleType.FIT_CENTER);load(image,uri,artId(a));return image;
    }
    protected void load(ImageView target,String source,int fallback) {
        target.setTag(source);
        target.setImageResource(fallback);
        if(source==null||source.isEmpty())return;
        Context ctx=target.getContext().getApplicationContext();
        IMAGES.execute(()->{
            Bitmap result=null;
            try {
                Uri uri=Uri.parse(source);
                if("https".equals(uri.getScheme())){
                    byte[] image=SupabaseClient.image(source);
                    if(image!=null){
                        BitmapFactory.Options options=new BitmapFactory.Options();
                        options.inJustDecodeBounds=true;
                        BitmapFactory.decodeByteArray(image,0,image.length,options);
                        options.inSampleSize=Math.max(1,Math.max(options.outWidth,options.outHeight)/1000);
                        options.inJustDecodeBounds=false;
                        result=BitmapFactory.decodeByteArray(image,0,image.length,options);
                    }
                }else if(Build.VERSION.SDK_INT>=28){
                    result=ImageDecoder.decodeBitmap(ImageDecoder.createSource(ctx.getContentResolver(),uri),(decoder,info,d)->{
                        decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
                        decoder.setTargetSampleSize(Math.max(1,Math.max(info.getSize().getWidth(),info.getSize().getHeight())/1000));
                    });
                } else {
                    BitmapFactory.Options options=new BitmapFactory.Options();options.inSampleSize=2;
                    try(InputStream in=ctx.getContentResolver().openInputStream(uri)){result=BitmapFactory.decodeStream(in,null,options);}
                }
            }catch(Exception ignored){ /* Keep the product illustration when a document is no longer accessible. */ }
            final Bitmap bitmap=result;
            target.post(()->{if(bitmap!=null&&source.equals(target.getTag()))target.setImageBitmap(bitmap);});
        });
    }
    protected String cover(Product p){return p.images.isEmpty()?null:p.images.get(0);}
    protected int pictureCount(Product product){
        return product.images.isEmpty()?(product.id==1?CAMERA_GALLERY.length:1):product.images.size();
    }
    protected int pictureResource(Product product,int index){
        return product.id==1&&product.images.isEmpty()?CAMERA_GALLERY[index]:artId(product.art);
    }
    protected View productCard(Product p,boolean grid,boolean wish,Runnable repaint){
        return productCard(p,grid,wish,repaint,null);
    }
    protected View productCard(Product p,boolean grid,boolean wish,Runnable repaint,Bundle pictures){
        CardProductBinding b=CardProductBinding.inflate(getLayoutInflater());
        if(!grid){
            b.getRoot().setOrientation(LinearLayout.HORIZONTAL);
            b.artFrame.setLayoutParams(new LinearLayout.LayoutParams(dp(124),dp(140)));
            b.caption.setLayoutParams(new LinearLayout.LayoutParams(0,-2,1));
            b.name.setMinLines(1);
        }
        b.artFrame.setBackgroundColor(artBg(p.art));
        if(pictures==null||pictureCount(p)==1)load(b.image,cover(p),artId(p.art));
        else bindCardPictures(b,p,pictures);
        b.hot.setVisibility(p.hot()?View.VISIBLE:View.GONE);
        b.newTag.setVisibility(p.recent()?View.VISIBLE:View.GONE);
        b.name.setText(p.name);b.price.setText(p.price());b.price.setTextColor(color(p.rate==0?R.color.sb_success:R.color.sb_accent));
        b.deposit.setText(p.deposit>0?getString(R.string.sb_product_deposit,money(p.deposit)):
                getString(R.string.sb_product_no_deposit));
        b.location.setText(p.location);
        b.quantity.setText(getString(R.string.sb_product_quantity,p.quantity));
        bindFavorite(b.favorite,p,wish?repaint:null);
        b.chatAction.setVisibility(wish?View.VISIBLE:View.GONE);
        click(b.chatAction,0,()->openChat(p));
        click(b.getRoot(),R.drawable.sb_card,()->open(R.id.product,p.id));
        return b.getRoot();
    }
    private void bindCardPictures(CardProductBinding card,Product product,Bundle pictures){
        String key=Integer.toString(product.id);
        int count=pictureCount(product);
        card.imagePrevious.setVisibility(View.VISIBLE);
        card.imageNext.setVisibility(View.VISIBLE);
        card.imagePrevious.setContentDescription(getString(R.string.sb_previous_product_image,product.name));
        card.imageNext.setContentDescription(getString(R.string.sb_next_product_image,product.name));
        showCardPicture(card,product,Math.floorMod(pictures.getInt(key),count),count);
        card.imagePrevious.setOnClickListener(v->advanceCardPicture(card,product,pictures,key,count,-1));
        card.imageNext.setOnClickListener(v->advanceCardPicture(card,product,pictures,key,count,1));
    }
    private void advanceCardPicture(CardProductBinding card,Product product,Bundle pictures,String key,int count,int step){
        int index=Math.floorMod(pictures.getInt(key)+step,count);
        pictures.putInt(key,index);
        showCardPicture(card,product,index,count);
    }
    private void showCardPicture(CardProductBinding card,Product product,int index,int count){
        String source=product.images.isEmpty()?null:product.images.get(index);
        load(card.image,source,pictureResource(product,index));
        String position=getString(R.string.sb_product_image_position,index+1,count);
        ViewCompat.setStateDescription(card.imagePrevious,position);
        ViewCompat.setStateDescription(card.imageNext,position);
    }
    protected void bindFavorite(ImageButton view,Product product,Runnable repaint){
        var owner=getViewLifecycleOwner();
        Observer<State> show=updated->{
            boolean selected=updated.favorites.contains(product.id);
            view.setImageResource(selected?R.drawable.sb_ic_heart_filled:R.drawable.sb_ic_heart);
            view.setImageTintList(ColorStateList.valueOf(selected?PINK:color(R.color.sb_ink)));
            view.setSelected(selected);
            view.setContentDescription(getString(selected?R.string.sb_remove_product_favorite:
                    R.string.sb_add_product_favorite,product.name));
        };
        show.onChanged(state);
        view.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener(){
            @Override public void onViewAttachedToWindow(View v){vm.changes().observe(owner,show);}
            @Override public void onViewDetachedFromWindow(View v){vm.changes().removeObserver(show);}
        });
        if(view.isAttachedToWindow())vm.changes().observe(owner,show);
        click(view,R.drawable.sb_card,()->{
            vm.favorite(product.id);
            if(repaint!=null)repaint.run();
        });
    }
    protected View productSummary(Product p,String second){
        LinearLayout row=row();ImageView pic=image(p.art,cover(p),false);
        row.addView(pic,new LinearLayout.LayoutParams(dp(60),dp(60)));
        LinearLayout words=col();words.setPadding(dp(12),0,0,0);
        add(words,text(p.name,14,R.color.sb_ink,true),0);add(words,meta(second),4);
        weight(row,words);return row;
    }
    protected <T> void list(RecyclerView list,List<T> data,int columns,Function<T,View> factory){
        list.setLayoutManager(new GridLayoutManager(requireContext(),columns));
        list.setAdapter(new Rows<>(data,factory,dp(5)));
    }
    protected <T> void embedded(LinearLayout parent,List<T> data,int columns,Function<T,View> factory){
        RecyclerView list=new RecyclerView(requireContext());list.setNestedScrollingEnabled(false);list.setClipToPadding(false);
        list(list,data,columns,factory);add(parent,list,4);
    }
    protected <T> void pageList(List<T> data,int columns,Function<T,View> factory){
        frame.items.setVisibility(View.VISIBLE);frame.scroll.setVisibility(View.GONE);
        list(frame.items,data,columns,factory);
    }
    protected String date(LocalDate date){return date.format(DateTimeFormatter.ofPattern("dd/MM/yyyy"));}
    protected void missing(String title){header(title);empty(frame.content,"!",title,"Vui lòng quay lại và thử lại.","Quay lại",this::back);}
    protected static final class Rows<T> extends RecyclerView.Adapter<Rows.Holder>{
        final List<T> data;final Function<T,View> factory;final int margin;
        Rows(List<T> data,Function<T,View> factory,int margin){this.data=new ArrayList<>(data);this.factory=factory;this.margin=margin;}
        @NonNull @Override public Holder onCreateViewHolder(@NonNull ViewGroup parent,int viewType){
            FrameLayout container=new FrameLayout(parent.getContext());
            RecyclerView.LayoutParams lp=new RecyclerView.LayoutParams(-1,-2);lp.setMargins(margin,margin,margin,margin);
            container.setLayoutParams(lp);return new Holder(container);
        }
        @Override public void onBindViewHolder(@NonNull Holder holder,int pos){
            holder.container.removeAllViews();holder.container.addView(factory.apply(data.get(pos)),new FrameLayout.LayoutParams(-1,-2));
        }
        @Override public int getItemCount(){return data.size();}
        static final class Holder extends RecyclerView.ViewHolder {
            final FrameLayout container;
            Holder(FrameLayout container){super(container);this.container=container;}
        }
    }
}
