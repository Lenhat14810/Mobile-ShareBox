package com.example.shareboxapp.ui;

import android.animation.ObjectAnimator;
import android.annotation.SuppressLint;
import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.InsetDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.StyleSpan;
import android.view.Gravity;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.*;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.content.res.AppCompatResources;
import androidx.core.view.ViewCompat;
import androidx.recyclerview.widget.ConcatAdapter;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import com.example.shareboxapp.R;
import com.example.shareboxapp.data.ListingFilters.Condition;
import com.example.shareboxapp.data.ListingFilters.Location;
import com.example.shareboxapp.data.ListingFilters.PriceRange;
import com.example.shareboxapp.databinding.ComponentHomeHeroBinding;
import com.example.shareboxapp.databinding.ComponentSystemErrorBinding;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import java.util.stream.Collectors;
import static com.example.shareboxapp.data.Models.*;

public final class CatalogPages {
    private CatalogPages(){}
    private static final String[] CATEGORY={"Tất cả","Điện tử","Laptop","Đồ gia dụng","Thể thao","Dụng cụ","Điện thoại","Sách","Nội thất","Khác"};
    private static final String[] ORDER={"Mới nhất","Giá tăng dần","Giá giảm dần"};
    static List<Product> available(State state,String query){
        String needle=search(query);
        return state.products.stream().filter(p->p.status==Status.ACTIVE &&
            search(p.name+" "+p.category+" "+p.location+" "+p.description).contains(needle)).collect(Collectors.toList());
    }

    public static final class Home extends Page {
        public Home(){super(R.layout.screen_home);}
        @Override protected void render(){
            homeHeader();

            LinearLayout suggestions=col(), results=col();
            final EditText[] searchInput={null};
            final Consumer<String> submit=query->{
                if(searchInput[0]!=null&&!value(searchInput[0]).equals(query)){
                    searchInput[0].setText(query);
                    searchInput[0].setSelection(query.length());
                }
                memory.putString("query",query);memory.putString("committed",query);
                suggestions.removeAllViews();showResults(results,query);
                keyboardHide(frame.content);
            };
            LinearLayout bar=searchBar(frame.content,getString(R.string.sb_product_search_hint),memory.getString("query",""),query->{
                memory.putString("query",query);
                if(query.isEmpty()){memory.remove("committed");results.removeAllViews();}
                suggest(suggestions,query,submit);
            },submit);
            searchInput[0]=(EditText)bar.getChildAt(1);
            bar.getChildAt(1).setOnFocusChangeListener((v,focus)->{if(focus)suggest(suggestions,memory.getString("query",""),submit);});
            frame.content.setFocusableInTouchMode(true);
            frame.content.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            frame.content.requestFocus();
            add(frame.content,suggestions,0);add(frame.content,results,0);
            showResults(results,memory.getString("committed",""));
            hero();
            if(host.showsHomeAiShortcut()){
                add(frame.content,textAction(getString(R.string.sb_open_ai),()->open(R.id.ai_chat)),4);
            }
            List<Product> products=available(state,"");
            featured("Sản phẩm nổi bật",products.stream().filter(Product::hot).collect(Collectors.toList()));
            featured("Sản phẩm mới đăng",products.stream().filter(p->!p.hot()&&p.recent())
                    .sorted(Comparator.comparing((Product p)->p.posted).reversed()).collect(Collectors.toList()));
            featured("Khám phá thêm",products.stream().filter(p->!p.hot()&&!p.recent()).collect(Collectors.toList()));
        }
        private void homeHeader(){
            LinearLayout header=frame.header;
            int touchTarget=getResources().getDimensionPixelSize(R.dimen.sb_touch_target);
            header.setLayoutParams(new LinearLayout.LayoutParams(-1,-2));
            header.setMinimumHeight(0);
            header.setPaddingRelative(dp(8),dp(4),dp(8),dp(4));
            header.setBackgroundResource(R.drawable.sb_home_header);
            header.setElevation(0);
            header.setVisibility(View.VISIBLE);

            View avatar=avatar(initials(state.profile.name));
            if(state.profile.photo!=null){
                ImageView photo=image(Art.CAMERA,state.profile.photo,false);
                photo.setPadding(0,0,0,0);
                photo.setScaleType(ImageView.ScaleType.CENTER_CROP);
                avatar=photo;
            }
            click(avatar,0,()->host.openTab(R.id.profile));
            avatar.setContentDescription(getString(R.string.sb_open_profile,state.profile.name));
            GradientDrawable circle=new GradientDrawable();
            circle.setShape(GradientDrawable.OVAL);
            circle.setColor(color(R.color.sb_tint));
            avatar.setBackground(new RippleDrawable(ColorStateList.valueOf(0x24265de6),circle,null));
            avatar.setClipToOutline(true);
            header.addView(avatar,new LinearLayout.LayoutParams(touchTarget,touchTarget));

            String[] parts=state.profile.name.trim().split("\\s+");
            String name=parts.length>1?parts[parts.length-2]+" "+parts[parts.length-1]:parts[0];
            TextView username=text(name,18,R.color.sb_ink,true);
            username.setSingleLine(true);
            username.setEllipsize(TextUtils.TruncateAt.END);
            username.setTranslationY(dp(5));
            String financeLabel=getString(R.string.sb_home_finance);
            TextView finance=textAction(getString(R.string.sb_home_finance_link,financeLabel),()->open(R.id.finance));
            finance.setTextSize(12);
            var cardIcon=AppCompatResources.getDrawable(requireContext(),R.drawable.sb_ic_finance);
            if(cardIcon!=null){
                int side=Math.round(finance.getTextSize());
                cardIcon.setBounds(0,0,side,side);
                cardIcon.setTint(finance.getCurrentTextColor());
                finance.setCompoundDrawablesRelative(cardIcon,null,null,null);
                finance.setCompoundDrawablePadding(dp(4));
            }
            finance.setContentDescription(financeLabel);
            finance.setGravity(Gravity.CENTER);
            finance.setMinHeight(dp(30));
            finance.setPaddingRelative(dp(2),0,dp(2),0);
            LinearLayout identity=col();
            add(identity,username,0);
            FrameLayout financeSlot=new FrameLayout(requireContext());
            financeSlot.setMinimumHeight(getResources().getDimensionPixelSize(R.dimen.sb_home_finance_height));
            financeSlot.addView(finance,new FrameLayout.LayoutParams(-2,-2,Gravity.START|Gravity.CENTER_VERTICAL));
            add(identity,financeSlot,0);
            LinearLayout.LayoutParams identitySize=new LinearLayout.LayoutParams(0,-2,1);
            identitySize.setMarginStart(dp(8));
            identitySize.setMarginEnd(dp(8));
            header.addView(identity,identitySize);

            header.addView(headerIcon(state.dark?R.drawable.sb_ic_sun:R.drawable.sb_ic_moon,
                    state.dark?"Chế độ sáng":"Chế độ tối",()->host.dark(!state.dark)));
            FrameLayout notification=new FrameLayout(requireContext());
            notification.addView(headerIcon(R.drawable.sb_ic_bell,"Thông báo",()->open(R.id.notifications)),
                    new FrameLayout.LayoutParams(touchTarget,touchTarget));
            long unread=state.notices.stream().filter(n->!n.read).count();
            if(unread>0){
                TextView badge=text(Long.toString(unread),12,R.color.sb_paper,true);
                badge.setBackground(shape(color(R.color.sb_error),20));
                badge.setPadding(dp(5),dp(2),dp(5),dp(2));
                notification.addView(badge,new FrameLayout.LayoutParams(-2,-2,Gravity.END|Gravity.TOP));
            }
            header.addView(notification,new LinearLayout.LayoutParams(touchTarget+dp(4),touchTarget));
        }
        private ImageButton headerIcon(int drawable,String label,Runnable action){
            ImageButton button=icon(drawable,label,false,action);
            button.setPadding(dp(9),dp(9),dp(9),dp(9));
            return button;
        }
        private void hero(){
            ComponentHomeHeroBinding hero=ComponentHomeHeroBinding.inflate(getLayoutInflater(),frame.content,false);
            ViewCompat.setAccessibilityHeading(hero.heroTitle,true);
            add(hero.heroWords,button(getString(R.string.sb_home_hero_action),false,()->host.openTab(R.id.explore)),12);
            add(frame.content,hero.getRoot(),14);
        }
        private void featured(String title,List<Product> data){
            if(data.isEmpty())return;
            LinearLayout bar=row();
            TextView heading=this.title(title);
            ViewCompat.setAccessibilityHeading(heading,true);
            weight(bar,heading);
            bar.addView(textAction("Xem tất cả",()->host.openTab(R.id.explore)));
            add(frame.content,bar,12);
            embedded(frame.content,data.subList(0,Math.min(4,data.size())),2,p->productCard(p,true,false,()->{}));
        }
        private void suggest(LinearLayout group,String query,Consumer<String> search){
            group.removeAllViews();
            LinearLayout card=panel();
            add(card,title(query.trim().isEmpty()?"Tìm kiếm phổ biến":"Gợi ý sản phẩm"),0);
            List<String> terms=query.trim().isEmpty()?Arrays.asList("Máy ảnh","Laptop","Loa","Máy khoan","Xe đạp","Giáo trình"):
                    available(state,query).stream().map(p->p.name).limit(5).collect(Collectors.toList());
            if(terms.isEmpty())add(card,meta("Chưa có gợi ý khớp"),8);
            for(String term:terms){
                TextView result=button(term,false,()->search.accept(term));
                int start=search(term).indexOf(search(query));
                if(!query.isEmpty()&&start>=0&&start+query.length()<=term.length()){
                    SpannableString bold=new SpannableString(term);
                    bold.setSpan(new StyleSpan(android.graphics.Typeface.BOLD),start,start+query.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    result.setText(bold);
                }
                add(card,result,3);
            }
            if(!query.trim().isEmpty())add(card,button("Tìm “"+query+"”",true,()->search.accept(query)),6);
            add(group,card,6);
        }
        private void showResults(LinearLayout group,String query){
            group.removeAllViews();
            if(query.trim().isEmpty())return;
            List<Product> results=available(state,query);
            add(group,title(results.size()+" sản phẩm cho “"+query+"”"),12);
            if(results.isEmpty())empty(group,"⌕","Không tìm thấy sản phẩm","Thử từ khóa khác hoặc xem tất cả sản phẩm.","Xem tất cả",()->host.openTab(R.id.explore));
            else embedded(group,results,2,p->productCard(p,true,false,()->{}));
        }
    }

    public static final class Explore extends Page {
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
        private ImageButton gridOption,listOption;
        private Bundle cardPictures;
        private GridLayoutManager resultsLayout;
        private ConcatAdapter resultsAdapter;
        private RecyclerView.Adapter<?> cards;
        private boolean emptyResults;
        public Explore(){super(R.layout.screen_explore);}
        @Override protected void render(){
            frame.above.setPadding(dp(16),dp(12),dp(16),dp(3));
            searchBar(frame.above,getString(R.string.sb_product_search_hint),memory.getString("query",""),
                    s->{memory.putString("query",s);results();},null);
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
            resultsLayout=new GridLayoutManager(requireContext(),2);
            resultsLayout.setSpanSizeLookup(new GridLayoutManager.SpanSizeLookup(){
                @Override public int getSpanSize(int position){
                    return position==0||emptyResults?resultsLayout.getSpanCount():1;
                }
            });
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

            TextView free=filterOption("Miễn phí");
            free.setSelected(memory.getBoolean("free"));
            clickFilterControl(free,()->{
                boolean active=!memory.getBoolean("free");
                memory.putBoolean("free",active);
                free.setSelected(active);
                results();
            });
            TextView price=picker(getString(R.string.sb_daily_price_filter),getString(R.string.sb_daily_price_title),
                    "price_range",PRICE_LABELS);
            TextView location=picker("Địa điểm","Địa điểm","location_filter",LOCATION_LABELS);
            TextView condition=picker("Tình trạng","Tình trạng","condition_filter",CONDITION_LABELS);
            filterChoices=col();
            add(filters,filterChoices,0);
            filterControls=new TextView[]{free,price,location,condition};
            for(TextView control:filterControls){
                control.setTextSize(12);
                control.setMinHeight(getResources().getDimensionPixelSize(R.dimen.sb_touch_target));
                control.setBackground(new InsetDrawable(control.getBackground(),0,dp(4),0,dp(4)));
                control.setPaddingRelative(dp(8),dp(3),dp(8),dp(3));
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
            for(String key:new String[]{"category","free","price_range","location_filter","condition_filter"}){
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
                AlertDialog.Builder dialog=new AlertDialog.Builder(requireContext())
                        .setTitle(title)
                        .setSingleChoiceItems(labels,previous,(window,index)->{
                            apply.accept(index);
                            window.dismiss();
                        })
                        .setNegativeButton("Đóng",null);
                if(previous>=0)dialog.setNeutralButton("Bỏ lọc",(window,which)->apply.accept(-1));
                dialog.show();
            });
            return control;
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
            option.setMinWidth(dp(48));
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
                option.setPaddingRelative(dp(8),0,dp(8),0);
                categories.options.addView(option,new LinearLayout.LayoutParams(-2,-2));
            }
            categories.select(categories.options.getChildAt(memory.getInt("category")),false);
        }
        private void results(){
            if(filterFeedback==null||frame==null)return;
            int c=memory.getInt("category"),order=memory.getInt("sort");
            boolean grid=!memory.getBoolean("list"),free=memory.getBoolean("free");
            int price=memory.getInt("price_range",-1),location=memory.getInt("location_filter",-1);
            int condition=memory.getInt("condition_filter",-1);
            List<Product> data=available(state,memory.getString("query","")).stream().filter(p->
                    (c==0||p.category.equals(CATEGORY[c]))&&(!free||p.rate==0)&&
                    (price<0||PRICES[price].contains(p.rate))&&
                    (location<0||Location.fromAddress(p.location)==LOCATIONS[location])&&
                    (condition<0||Condition.fromStored(p.condition)==CONDITIONS[condition])).collect(Collectors.toList());
            if(order==1)data.sort(Comparator.comparingLong(p->p.rate));
            else if(order==2)data.sort(Comparator.comparingLong((Product p)->p.rate).reversed());
            else data.sort(Comparator.comparing((Product p)->p.posted).reversed());
            filterFeedback.removeAllViews();
            clearAction=null;
            boolean filtered=c!=0||free||price>=0||location>=0||condition>=0;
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
            emptyResults=data.isEmpty();
            resultsLayout.setSpanCount(grid?2:1);
            if(emptyResults){
                LinearLayout message=col();
                empty(message,"⌕","Không có kết quả",
                        filtered?"Thử từ khóa khác hoặc bỏ bớt bộ lọc.":"Thử một từ khóa khác.","",null);
                cards=singleRow(message);
            }else cards=new Rows<>(data,p->productCard(p,grid,false,()->{},cardPictures),dp(5));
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
            clickFilterControl(sort,()->{
                memory.putInt("sort",(memory.getInt("sort")+1)%ORDER.length);
                results();
            });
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
            gridOption=viewMode(R.drawable.sb_ic_grid,"Dạng lưới",false);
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

    public static final class Detail extends Page{
        public Detail(){super(R.layout.screen_product);}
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
            add(box,text(p.id==1?p.name+" kèm lens 18-55mm":p.name,23,R.color.sb_ink,true),10);
            add(box,text(p.price(),25,p.rate==0?R.color.sb_success:R.color.sb_accent,true),8);
            add(box,meta("⌖  "+p.location+"  ·  "+p.category),9);
            add(box,RatingView.create(this,state.productRating(p.id)),7);
            add(box,meta(p.goodReviews+" đánh giá từ 4 sao · "+p.rentals+" lượt thuê"),4);
            add(box,meta("◇  Số lượng: "+p.quantity),7);
            LinearLayout deposit=panel();
            add(deposit,title(p.deposit==0?"Không cần đặt cọc":"Tiền đặt cọc "+money(p.deposit)),0);
            add(deposit,meta("Tách riêng khỏi phí thuê, hoàn lại khi trả đồ nguyên vẹn"),5);
            add(box,deposit,14);
            add(box,title("Mô tả"),15);add(box,meta(p.description.isEmpty()?"Chưa cập nhật":p.description),6);
            calendar(p);
            LinearLayout owner=panel();
            add(owner,productSummary(p,p.owner),0);
            add(owner,meta("Thường phản hồi trong 15 phút · “Chủ đồ thân thiện, đồ đúng mô tả.”"),8);
            if(state.preferences.getOrDefault("Hiển thị số điện thoại",false)&&p.own&&state.transactions.stream().anyMatch(t->t.productId==p.id))
                add(owner,meta(state.profile.phone),6);
            add(box,owner,14);
            add(box,meta("Bạn có thể thương lượng qua chat trước khi gửi yêu cầu chính thức."),10);
            footer("Chat với chủ sản phẩm",true,()->openChat(p));
            footer("Yêu cầu giao dịch",false,()->{
                LocalDate start=selected("from");
                LocalDate end=selected("until");
                openRequest(p,start==null?DEMO:start,start==null?3:rangeDays(start,end));
            });
        }
        private void gallery(Product p){
            FrameLayout frameImage=new FrameLayout(requireContext());frameImage.setBackgroundColor(artBg(p.art));
            int count=pictureCount(p);
            int shown=memory.getInt("picture")%count;
            ImageView art=image(p.art,p.images.isEmpty()?null:p.images.get(shown),true);
            if(p.images.isEmpty())art.setImageResource(pictureResource(p,shown));
            FrameLayout.LayoutParams picture=new FrameLayout.LayoutParams(-1,-1);picture.setMargins(dp(40),dp(28),dp(40),dp(20));frameImage.addView(art,picture);
            FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(dp(48),dp(48),Gravity.TOP|Gravity.START);lp.setMargins(dp(12),dp(10),dp(12),0);
            frameImage.addView(icon(R.drawable.sb_ic_back,"Quay lại",this::back),lp);
            LinearLayout menu=row();
            ImageButton heart=icon(R.drawable.sb_ic_heart,"Yêu thích",()->{});
            bindFavorite(heart,p,null);
            menu.addView(heart);
            ImageButton report=icon(R.drawable.sb_ic_flag,"Báo cáo sản phẩm",()->report(p));
            LinearLayout.LayoutParams reportSize=new LinearLayout.LayoutParams(
                    (LinearLayout.LayoutParams)report.getLayoutParams());
            reportSize.setMarginStart(dp(8));
            menu.addView(report,reportSize);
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
        private LocalDate selected(String key){return memory.containsKey(key)?LocalDate.ofEpochDay(memory.getLong(key)):null;}
        private void calendar(Product p){
            YearMonth month=YearMonth.from(DEMO).plusMonths(memory.getInt("month"));
            LocalDate start=selected("from"),end=selected("until");
            LinearLayout card=panel();
            card.setClipToOutline(true);
            add(card,title("Lịch trống"),0);
            LinearLayout bar=row();
            int offset=memory.getInt("month");
            bar.addView(icon(R.drawable.sb_ic_back,getString(R.string.sb_previous_month),false,
                    ()->{memory.putInt("month",offset-1);refresh();}));
            TextView monthLabel=meta("Tháng "+month.getMonthValue()+"/"+month.getYear());
            monthLabel.setGravity(Gravity.CENTER);
            weight(bar,monthLabel);
            bar.addView(icon(R.drawable.sb_ic_next,getString(R.string.sb_next_month),false,
                    ()->{memory.putInt("month",offset+1);refresh();}));
            add(card,bar,0);
            LinearLayout weekdays=row();
            for(String l:new String[]{"T2","T3","T4","T5","T6","T7","CN"}){
                TextView day=meta(l);day.setGravity(Gravity.CENTER);weight(weekdays,day);
            }
            add(card,weekdays,6);
            int shift=month.atDay(1).getDayOfWeek().getValue()-1;
            for(int r=0;r<(shift+month.lengthOfMonth()+6)/7;r++){
                LinearLayout week=row();
                for(int c=0;c<7;c++){
                    int number=r*7+c-shift+1;
                    if(number<1||number>month.lengthOfMonth()){weight(week,new View(requireContext()));continue;}
                    LocalDate day=month.atDay(number);
                    boolean busy=!state.available(p.id,day,1);
                    boolean boundary=day.equals(start)||day.equals(end);
                    boolean between=start!=null&&end!=null&&day.isAfter(start)&&day.isBefore(end);
                    TextView cell=text(""+number,12,busy?R.color.sb_calendar_busy_text:R.color.sb_ink,boundary);
                    cell.setGravity(Gravity.CENTER);cell.setMinHeight(dp(47));
                    String stateLabel;
                    if(busy){
                        cell.setBackground(shape(color(R.color.sb_calendar_busy),12));
                        cell.setEnabled(false);
                        stateLabel=getString(R.string.sb_calendar_reserved);
                    }else{
                        if(boundary){cell.setTextColor(WHITE);cell.setBackground(shape(color(R.color.sb_calendar_selected),12));}
                        else if(between){
                            cell.setTextColor(color(R.color.sb_calendar_range_text));
                            cell.setBackground(shape(color(R.color.sb_calendar_range),12));
                        }
                        stateLabel=getString(boundary||between?R.string.sb_calendar_selected:R.string.sb_calendar_available);
                        cell.setSelected(boundary||between);
                        cell.setFocusable(true);
                        cell.setOnClickListener(v->selectDate(p,day,start,end));
                    }
                    cell.setContentDescription(getString(R.string.sb_calendar_day,date(day),stateLabel));
                    weight(week,cell);
                }
                add(card,week,2);
            }
            LinearLayout legend=row();
            weight(legend,dateKey(R.color.sb_calendar_selected,R.string.sb_calendar_selected));
            weight(legend,dateKey(R.color.sb_calendar_busy,R.string.sb_calendar_reserved));
            add(card,legend,8);
            TextView selection;
            if(start!=null){
                int days=rangeDays(start,end);
                selection=text((p.rate==0?"Mượn ":"Thuê ")+days+" ngày · Phí "+money(days*p.rate)+" + cọc "+money(p.deposit),
                        14,R.color.sb_success,true);
            }else selection=meta("Chọn ngày nhận và ngày trả để xem chi phí.");
            selection.setBackgroundResource(R.drawable.sb_tint);
            selection.setPaddingRelative(dp(10),dp(8),dp(10),dp(8));
            add(card,selection,8);
            add(frame.content,card,12);
        }
        private View dateKey(int tone,int label){
            LinearLayout key=row();
            View swatch=new View(requireContext());
            swatch.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            swatch.setBackground(shape(color(tone),5));
            key.addView(swatch,new LinearLayout.LayoutParams(dp(10),dp(10)));
            TextView text=meta(getString(label));
            text.setPaddingRelative(dp(5),0,dp(4),0);
            weight(key,text);
            return key;
        }
        private int rangeDays(LocalDate start,LocalDate end){
            return end==null?1:(int)ChronoUnit.DAYS.between(start,end)+1;
        }
        private void selectDate(Product p,LocalDate day,LocalDate start,LocalDate end){
            if(day.equals(end)||(end==null&&day.equals(start))){
                memory.remove("from");
                memory.remove("until");
            }else{
                long length=start==null?0:ChronoUnit.DAYS.between(start,day)+1;
                if(start==null||end!=null||length<1||length>14||!state.available(p.id,start,(int)length)){
                    memory.putLong("from",day.toEpochDay());memory.remove("until");
                }else memory.putLong("until",day.toEpochDay());
            }
            refresh();
        }
        private void report(Product p){
            String[] names={"Thông tin không đúng sự thật","Nghi ngờ lừa đảo","Hàng cấm hoặc vi phạm","Lý do khác"};
            int[] selected={-1};
            AlertDialog dialog=new AlertDialog.Builder(requireContext()).setTitle("Báo cáo sản phẩm")
                    .setSingleChoiceItems(names,-1,(d,i)->{selected[0]=i;((AlertDialog)d).getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(true);})
                    .setNegativeButton("Đóng",null).setPositiveButton("Gửi báo cáo",(d,n)->{
                        state.reports.add(p.id+" · "+names[selected[0]]);
                        vm.changed();shortNote("Đã gửi báo cáo. Đội ngũ ShareBox sẽ xem xét trong 24 giờ.");
                    }).create();
            dialog.show();dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(false);
        }
    }

    public static final class Wishlist extends Page {
        public Wishlist(){super(R.layout.screen_wishlist);}
        @Override protected void render(){
            header();
            List<Product> items=state.favorites.stream().map(state::product).filter(p->p!=null&&p.status!=Status.REMOVED).collect(Collectors.toList());
            frame.header.addView(meta(items.size()+" sản phẩm"));
            if(items.isEmpty())empty(frame.content,"♡","Chưa có sản phẩm yêu thích",
                    "Nhấn vào biểu tượng trái tim trên sản phẩm để lưu lại và xem sau.","Khám phá sản phẩm",()->host.openTab(R.id.explore));
            else pageList(items,2,p->productCard(p,true,true,this::refresh));
        }
    }

    public static final class States extends Page{
        private final Handler handler=new Handler(Looper.getMainLooper());
        private final List<ObjectAnimator> animations=new ArrayList<>();
        public States(){super(R.layout.screen_states);}
        @Override protected void render(){
            stopAnimations();header();
            int mode=memory.getInt("state",2);
            frame.above.setPadding(dp(16),0,dp(16),dp(5));
            chips(frame.above,new String[]{"Đang tải","Không có kết quả","Lỗi kết nối"},mode,i->{handler.removeCallbacksAndMessages(null);select(i);});
            searchBar(frame.above,getString(R.string.sb_product_search_hint),memory.getString("query",""),s->memory.putString("query",s),s->select(1));
            if(mode==0){
                for(int i=0;i<2;i++){
                    LinearLayout tiles=row();
                    for(int j=0;j<2;j++){
                        View card=new View(requireContext());card.setBackgroundResource(R.drawable.sb_tint);
                        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,dp(154),1);lp.setMargins(dp(4),0,dp(4),0);tiles.addView(card,lp);
                        ObjectAnimator alpha=ObjectAnimator.ofFloat(card,View.ALPHA,.42f,1f);alpha.setDuration(700);
                        alpha.setRepeatMode(ObjectAnimator.REVERSE);alpha.setRepeatCount(ObjectAnimator.INFINITE);alpha.start();animations.add(alpha);
                    }
                    add(frame.content,tiles,12);
                }
            }else if(mode==1){
                empty(frame.content,"⌕","Không tìm thấy sản phẩm","Thử đổi từ khóa, bỏ bớt bộ lọc hoặc hỏi ShareBox AI để được gợi ý.",
                        "Xóa bộ lọc",()->host.openTab(R.id.explore));
                add(frame.content,button("Hỏi ShareBox AI",false,()->open(R.id.ai_chat)),8);
            }else{
                space(frame.content,66);
                ComponentSystemErrorBinding error=ComponentSystemErrorBinding.inflate(getLayoutInflater(),frame.content,false);
                click(error.retry,R.drawable.sb_blue,()->{
                    select(0);handler.postDelayed(()->{if(frame!=null)host.openTab(R.id.explore);},900);
                });
                add(frame.content,error.getRoot(),4);
            }
        }
        private void select(int mode){memory.putInt("state",mode);refresh();}
        private void stopAnimations(){for(ObjectAnimator a:animations)a.cancel();animations.clear();}
        @Override public void onDestroyView(){handler.removeCallbacksAndMessages(null);stopAnimations();super.onDestroyView();}
    }
}
