package com.example.shareboxapp.ui.catalog;

import android.annotation.SuppressLint;
import android.content.res.ColorStateList;
import android.graphics.drawable.InsetDrawable;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.*;
import android.app.Dialog;
import android.view.Window;
import androidx.appcompat.content.res.AppCompatResources;
import androidx.recyclerview.widget.ConcatAdapter;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import com.example.shareboxapp.R;
import com.example.shareboxapp.ui.VoiceInputController;
import com.example.shareboxapp.data.ListingFilters.Condition;
import com.example.shareboxapp.data.ListingFilters.Location;
import com.example.shareboxapp.data.ListingFilters.PriceRange;
import com.example.shareboxapp.ui.Page;
import java.util.*;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import java.util.stream.Collectors;
import static com.example.shareboxapp.data.Models.*;
import static com.example.shareboxapp.ui.catalog.CatalogSearch.available;

public final class ExploreFragment extends Page {
    private static final String[] CATEGORY={"Tất cả","Điện tử","Laptop","Đồ gia dụng","Thể thao","Dụng cụ","Điện thoại","Sách","Nội thất","Khác"};
    private static final String[] ORDER={"Mới nhất","Giá tăng dần","Giá giảm dần"};

    private static final PriceRange[] PRICES=PriceRange.values();
    private static final Location[] LOCATIONS=Location.values();
    private static final Condition[] CONDITIONS=Condition.values();
    private static final String[] PRICE_LABELS=Arrays.stream(PRICES).map(price->price.label).toArray(String[]::new);
    private static final String[] LOCATION_LABELS=Arrays.stream(LOCATIONS).map(location->location.label).toArray(String[]::new);
    private static final String[] CONDITION_LABELS=Arrays.stream(CONDITIONS).map(condition->condition.label).toArray(String[]::new);
    private LinearLayout filters,filterFeedback,filterChoices;
    private TextView[] filterControls;
    private View allCategories,clearAction;
    private TextView sort;
    private Dialog filterDialog;
    private ImageButton gridOption,listOption;
    private Bundle cardPictures;
    private LinearLayoutManager resultsLayout;
    private ConcatAdapter resultsAdapter;
    private RecyclerView.Adapter<?> cards;
    private final VoiceInputController voice = new VoiceInputController(this);

    public ExploreFragment(){super(R.layout.screen_explore);}
    @Override public void onStart(){
        super.onStart();
        vm.refreshCatalog();
    }
    @Override protected void reloadPage(Consumer<Boolean> done){vm.refreshCatalog(done);}
    @Override protected void render(){
        frame.above.setPadding(dp(16),0,dp(16),dp(3));
        LinearLayout search = searchBar(tabHeader(),getString(R.string.sb_product_search_hint),memory.getString("query",""),
                s->{memory.putString("query",s);results();},null);
        search.setLayoutParams(new LinearLayout.LayoutParams(-1, -2));
        voice.attachSearch(search, vm, query -> {
            android.widget.EditText field = (android.widget.EditText) search.getChildAt(1);
            field.setText(query);
            field.setSelection(query.length());
        });
        cardPictures=memory.getBundle("card_pictures");
        if(cardPictures==null){
            cardPictures=new Bundle();
            memory.putBundle("card_pictures",cardPictures);
        }
        filters=col();
        add(frame.above,filters,8);
        renderFilters();
        LinearLayout resultsBar=col();
        resultsBar.setPadding(0,dp(4),0,0);
        filterFeedback=col();
        add(frame.above,filterFeedback,0);
        add(resultsBar,sortAndViewControls(),4);
        resultsLayout=new LinearLayoutManager(requireContext());
        cards=null;
        resultsAdapter=new ConcatAdapter(singleRow(resultsBar));
        frame.items.setLayoutManager(resultsLayout);
        frame.items.setAdapter(resultsAdapter);
        frame.items.setVisibility(View.VISIBLE);
        frame.scroll.setVisibility(View.GONE);
        results();
    }

    private RecyclerView.Adapter<RecyclerView.ViewHolder> singleRow(View view){
        return new RecyclerView.Adapter<RecyclerView.ViewHolder>(){
            @Override public RecyclerView.ViewHolder onCreateViewHolder(android.view.ViewGroup parent,int type){
                view.setLayoutParams(new RecyclerView.LayoutParams(-1,-2));
                return new RecyclerView.ViewHolder(view){};
            }
            @Override public void onBindViewHolder(RecyclerView.ViewHolder holder,int position){}
            @Override public int getItemCount(){return 1;}
        };
    }
    private void renderFilters(){
        filters.removeAllViews();
        ExploreCategoryStrip categories=new ExploreCategoryStrip(requireContext());
        FrameLayout categoryViewport=new FrameLayout(requireContext());
        int inset=getResources().getDimensionPixelSize(R.dimen.sb_explore_category_inset);
        var categorySurface=AppCompatResources.getDrawable(requireContext(),R.drawable.sb_explore_categories);
        var categoryBorder=AppCompatResources.getDrawable(requireContext(),R.drawable.sb_explore_category_border);
        categoryViewport.setBackground(new InsetDrawable(categorySurface,0,inset,0,inset));
        categoryViewport.setForeground(new InsetDrawable(categoryBorder,0,inset,0,inset));
        categoryViewport.setClipToOutline(true);
        categoryViewport.setPadding(0,0,0,0);
        categoryViewport.addView(categories,new FrameLayout.LayoutParams(-1,-2));
        addCategoryOptions(categories);
        allCategories=categories.options.getChildAt(0);
        add(filters,categoryViewport,0);

        TextView price=picker(getString(R.string.sb_daily_price_filter),getString(R.string.sb_daily_price_title),
                "price_range",PRICE_LABELS);
        TextView location=picker("Địa điểm","Địa điểm","location_filter",LOCATION_LABELS);
        TextView condition=picker("Tình trạng","Tình trạng","condition_filter",CONDITION_LABELS);
        filterChoices=col();
        add(filters,filterChoices,0);
        filterControls=new TextView[]{price,location,condition};
        for(TextView control:filterControls){
            control.setTextSize(12);
            control.setMinHeight(getResources().getDimensionPixelSize(R.dimen.sb_touch_target));
            control.setBackground(new InsetDrawable(control.getBackground(),0,dp(4),0,dp(4)));
            control.setPaddingRelative(dp(12),dp(3),dp(12),dp(3));
        }
        layoutFilterChoices();
        filterChoices.addOnLayoutChangeListener((view,left,top,right,bottom,oldLeft,oldTop,oldRight,oldBottom)->{
            if(right-left!=oldRight-oldLeft)view.post(()->{
                if(view==filterChoices&&view.isAttachedToWindow())layoutFilterChoices();
            });
        });
    }
    private void clearFilters(){
        boolean returnFocus=clearAction!=null&&clearAction.isAccessibilityFocused();
        for(String key:new String[]{"category","price_range","location_filter","condition_filter"}){
            memory.remove(key);
        }
        renderFilters();
        results();
        if(returnFocus){
            View all=allCategories;
            all.post(()->restoreFocusAfterClear(all));
        }
    }

    @SuppressLint("AccessibilityFocus")
    private void restoreFocusAfterClear(View all){
        // The TalkBack-focused Clear filters button was removed by the user's reset.
        if(all==allCategories&&clearAction==null&&all.isAttachedToWindow()&&all.isShown()){
            all.performAccessibilityAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS,null);
        }
    }

    private void layoutFilterChoices(){
        int available=filterChoices.getWidth();
        if(available==0)available=dp(getResources().getConfiguration().screenWidthDp)
                -frame.above.getPaddingStart()-frame.above.getPaddingEnd();
        int gap=dp(4),used=0;
        for(int i=0;i<filterChoices.getChildCount();i++){
            ((LinearLayout)filterChoices.getChildAt(i)).removeAllViews();
        }
        filterChoices.removeAllViews();
        LinearLayout group=null;
        for(TextView control:filterControls){
            int label=(int)Math.ceil(control.getPaint().measureText(control.getText().toString()));
            int width=Math.min(available,Math.max(control.getMinWidth(),
                    label+control.getPaddingStart()+control.getPaddingEnd()));
            if(group==null||used+gap+width>available){
                group=row();
                add(filterChoices,group,4);
                used=0;
            }
            LinearLayout.LayoutParams size=new LinearLayout.LayoutParams(width,-2);
            if(used>0)size.setMarginStart(gap);
            group.addView(control,size);
            used+=width+size.getMarginStart();
        }
    }
    private TextView picker(String label,String title,String key,String[] labels){
        TextView control=filterOption("");
        showPickerSelection(control,label,title,labels,memory.getInt(key,-1));
        clickFilterControl(control,()->{
            int previous=memory.getInt(key,-1);
            IntConsumer apply=index->{
                memory.putInt(key,index);
                showPickerSelection(control,label,title,labels,index);
                layoutFilterChoices();
                results();
            };
            showOptions(title,labels,previous,previous>=0,apply);
        });
        return control;
    }
    private void showOptions(String title,String[] labels,int selected,boolean clearable,IntConsumer apply){
        if(filterDialog!=null)return;
        Dialog dialog=new Dialog(requireContext());
        filterDialog=dialog;
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setTitle(title);
        LinearLayout panel=col();
        panel.setPadding(dp(18),dp(12),dp(18),dp(16));
        LinearLayout heading=row();
        weight(heading,text(title,18,R.color.sb_ink,true));
        heading.addView(icon(R.drawable.sb_ic_close,getString(R.string.sb_filter_close),false,dialog::dismiss));
        add(panel,heading,0);
        LinearLayout options=col();
        ScrollView scroll=new ScrollView(requireContext());
        scroll.addView(options);
        Consumer<String> filter=query->{
            String term=search(query.trim());
            options.removeAllViews();
            for(int i=0;i<labels.length;i++){
                if(!search(labels[i]).contains(term))continue;
                int index=i;
                boolean active=i==selected;
                TextView option=text(labels[i],15,active?R.color.sb_accent:R.color.sb_ink,active);
                option.setGravity(Gravity.CENTER_VERTICAL);
                option.setMinHeight(dp(48));
                option.setPaddingRelative(dp(14),dp(8),dp(14),dp(8));
                option.setSelected(active);
                click(option,active?R.drawable.sb_tint:0,dp(12),()->{
                    dialog.dismiss();
                    apply.accept(index);
                });
                add(options,option,3);
            }
            if(options.getChildCount()==0)add(options,meta(getString(R.string.sb_filter_no_results)),12);
            scroll.scrollTo(0,0);
        };
        if(labels.length>=8){
            EditText input=new androidx.appcompat.widget.AppCompatEditText(requireContext());
            input.setSingleLine();
            input.setHint(R.string.sb_filter_search);
            input.setTextSize(15);
            input.setTextColor(color(R.color.sb_ink));
            input.setHintTextColor(color(R.color.sb_input_hint));
            input.setBackgroundResource(R.drawable.sb_field_surface);
            input.setPaddingRelative(dp(14),0,dp(14),0);
            input.setMinHeight(dp(48));
            add(panel,input,6);
            watch(input,filter);
        }
        filter.accept("");
        panel.addView(scroll,new LinearLayout.LayoutParams(-1,-2,1f));
        if(clearable)add(panel,button(getString(R.string.sb_filter_reset),false,()->{
            dialog.dismiss();
            apply.accept(-1);
        }),12);
        dialog.setContentView(panel);
        dialog.setOnDismissListener(ignored->filterDialog=null);
        Window window=dialog.getWindow();
        window.setBackgroundDrawable(shape(color(R.color.sb_paper),22));
        window.setLayout(Math.min(dp(440),getResources().getDisplayMetrics().widthPixels-dp(32)),-2);
        dialog.show();
    }

    private void clickFilterControl(View control,Runnable action){
        click(control,R.drawable.sb_explore_sort,
                getResources().getDimension(R.dimen.sb_explore_control_corner),action);
    }
    private void showPickerSelection(TextView option,String label,String title,String[] labels,int index){
        option.setText(getString(R.string.sb_explore_picker_label,index<0?label:labels[index]));
        option.setSelected(index>=0);
        option.setContentDescription(index<0?title:title+" · "+labels[index]);
    }
    private TextView filterOption(String label){
        TextView option=text(label,13,R.color.sb_muted,true);
        option.setTextColor(new ColorStateList(new int[][]{{android.R.attr.state_selected},{}},
                new int[]{color(R.color.sb_accent),color(R.color.sb_muted)}));
        option.setGravity(Gravity.CENTER);
        option.setMinHeight(dp(48));
        option.setMinWidth(dp(54));
        return option;
    }
    private void addCategoryOptions(ExploreCategoryStrip categories){
        float corner=getResources().getDimension(R.dimen.sb_explore_category_corner);
        int inset=getResources().getDimensionPixelSize(R.dimen.sb_explore_category_inset);
        for(int i=0;i<CATEGORY.length;i++){
            int index=i;
            TextView option=filterOption(CATEGORY[i]);
            click(option,0,corner,()->{
                memory.putInt("category",index);
                categories.select(option,true);
                results();
            });
            option.setBackground(new InsetDrawable(option.getBackground(),0,inset,0,inset));
            option.setPaddingRelative(dp(10),0,dp(10),0);
            categories.options.addView(option,new LinearLayout.LayoutParams(-2,-2));
        }
        categories.select(categories.options.getChildAt(memory.getInt("category")),false);
    }
    private void results(){
        if(filterFeedback==null||frame==null)return;
        int c=memory.getInt("category"),order=memory.getInt("sort");
        boolean grid=!memory.getBoolean("list");
        int price=memory.getInt("price_range",-1),location=memory.getInt("location_filter",-1);
        int condition=memory.getInt("condition_filter",-1);
        List<Product> data=available(state,memory.getString("query","")).stream().filter(p->
                (c==0||p.category.equals(CATEGORY[c]))&&
                (price<0||PRICES[price].contains(p.rate))&&
                (location<0||Location.fromAddress(p.location)==LOCATIONS[location])&&
                (condition<0||Condition.fromStored(p.condition)==CONDITIONS[condition])).collect(Collectors.toList());
        if(order==1)data.sort(Comparator.comparingLong(p->p.rate));
        else if(order==2)data.sort(Comparator.comparingLong((Product p)->p.rate).reversed());
        else data.sort(Comparator.comparing((Product p)->p.posted).reversed());
        filterFeedback.removeAllViews();
        clearAction=null;
        boolean filtered=c!=0||price>=0||location>=0||condition>=0;
        if(filtered){
            LinearLayout filterStatus=row();
            weight(filterStatus,meta(data.size()+" kết quả"));
            clearAction=textAction(getString(R.string.sb_clear_filters),this::clearFilters);
            filterStatus.addView(clearAction);
            add(filterFeedback,filterStatus,0);
        }

        sort.setText(ORDER[order]);
        sort.setTextColor(color(order==0?R.color.sb_accent:R.color.sb_ink));
        sort.setSelected(order==0);
        sort.setContentDescription("Sắp xếp · "+ORDER[order]);
        showViewSelection(gridOption,grid,false);
        showViewSelection(listOption,!grid,true);

        if(cards!=null)resultsAdapter.removeAdapter(cards);
        if(data.isEmpty()){
            LinearLayout message=col();
            empty(message,"⌕","Không có kết quả",
                    filtered?"Thử từ khóa khác hoặc bỏ bớt bộ lọc.":"Thử một từ khóa khác.","",null);
            cards=singleRow(message);
        }else if(grid){
            Map<String,List<Product>> groups=new LinkedHashMap<>();
            for(Product product:data){
                groups.computeIfAbsent(product.category,key->new ArrayList<>()).add(product);
            }
            List<List<Product>> rows=new ArrayList<>();
            for(List<Product> group:groups.values())rows.addAll(productRows(group));
            cards=new Rows<>(rows,items->{
                LinearLayout section=col();
                String category=items.get(0).category;
                if(c==0 && items.get(0)==groups.get(category).get(0)){
                    TextView heading=title(category);
                    androidx.core.view.ViewCompat.setAccessibilityHeading(heading,true);
                    add(section,heading,12);
                }
                int bottom=items==rows.get(rows.size()-1)?96:8;
                add(section,productStrip(items,p->productCard(p,true,false,()->{},cardPictures),bottom),4);
                return section;
            },0);
        }else cards=new Rows<>(data,p->productCard(p,false,false,()->{},cardPictures),dp(5));
        resultsAdapter.addAdapter(cards);
        resultsLayout.scrollToPositionWithOffset(0,0);
    }
    private View sortAndViewControls(){
        LinearLayout bar=row();
        var configuration=getResources().getConfiguration();
        boolean compact=configuration.screenWidthDp<400||configuration.fontScale>1.15f;
        if(!compact)weight(bar,new Space(requireContext()));
        bar.addView(icon(R.drawable.sb_ic_heart,"Yêu thích",false,()->open(R.id.wishlist)));

        sort=text("",14,R.color.sb_ink,true);
        sort.setGravity(Gravity.CENTER);
        sort.setMinHeight(dp(48));
        sort.setLines(2);
        sort.setEllipsize(TextUtils.TruncateAt.END);
        clickFilterControl(sort,()->showOptions(getString(R.string.sb_filter_sort_title),ORDER,memory.getInt("sort"),false,index->{
            memory.putInt("sort",index);
            results();
        }));
        int padding=dp(8);
        sort.setPaddingRelative(padding,dp(4),padding,dp(4));
        int sortWidth=0;
        for(String label:ORDER)sortWidth=Math.max(sortWidth,(int)Math.ceil(sort.getPaint().measureText(label)));
        LinearLayout.LayoutParams sortSize=new LinearLayout.LayoutParams(compact?0:sortWidth+2*padding,-2,compact?1:0);
        sortSize.setMarginStart(dp(8));
        sortSize.setMarginEnd(dp(8));
        bar.addView(sort,sortSize);
        bar.addView(viewSwitcher());
        return bar;
    }

    private View viewSwitcher(){
        LinearLayout track=row();
        track.setBackground(shape(color(R.color.sb_canvas),16));
        gridOption=viewMode(R.drawable.sb_ic_grid,"Dạng thẻ ngang",false);
        listOption=viewMode(R.drawable.sb_ic_list,"Dạng danh sách",true);
        track.addView(gridOption);
        track.addView(listOption);
        return track;
    }

    private ImageButton viewMode(int drawable,String label,boolean list){
        return icon(drawable,label,false,()->setViewMode(list));
    }

    private void setViewMode(boolean list){
        memory.putBoolean("list",list);
        results();
    }

    private void showViewSelection(ImageButton option,boolean selected,boolean list){
        if(option.isSelected()==selected)return;
        option.setSelected(selected);
        option.setImageTintList(ColorStateList.valueOf(color(selected?R.color.sb_accent:R.color.sb_ink)));
        if(selected)option.setBackgroundResource(R.drawable.sb_explore_view_selected);
        else click(option,0,()->setViewMode(list));
        option.setPadding(dp(12),dp(12),dp(12),dp(12));
    }

    @Override public void onDestroyView(){
        if(filterDialog!=null)filterDialog.dismiss();
        filters=null;
        filterFeedback=null;
        allCategories=null;
        clearAction=null;
        sort=null;
        gridOption=null;
        listOption=null;
        cardPictures=null;
        super.onDestroyView();
    }
}
