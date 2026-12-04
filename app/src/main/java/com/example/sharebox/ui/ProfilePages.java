package com.example.shareboxapp.ui;

import android.annotation.SuppressLint;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Rect;
import android.net.Uri;
import android.os.Bundle;
import android.text.InputFilter;
import android.text.InputType;
import android.text.method.PasswordTransformationMethod;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.*;
import androidx.activity.OnBackPressedCallback;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AlertDialog;
import androidx.core.view.OneShotPreDrawListener;
import androidx.core.view.ViewCompat;
import androidx.core.widget.TextViewCompat;
import com.example.shareboxapp.R;
import com.example.shareboxapp.data.ListingFilters.Condition;
import java.time.LocalDate;
import java.util.*;
import java.util.stream.Collectors;
import static com.example.shareboxapp.data.Models.*;

public final class ProfilePages {
    private ProfilePages(){}
    private static final String EMAIL_NOTE="Email dùng để đăng nhập nên không thể thay đổi.";
    private static final String[] CATEGORIES={"Điện tử","Điện thoại","Laptop","Đồ gia dụng","Thời trang","Thể thao","Sách","Dụng cụ","Nội thất","Khác"};
    private static final Condition[] CONDITIONS=Condition.values();
    private static final String[] CONDITION_LABELS=Arrays.stream(CONDITIONS).map(c->c.label).toArray(String[]::new);

    private abstract static class AccountPage extends Page {
        AccountPage(int layout){super(layout);}
        protected void menu(LinearLayout parent,int icon,String label,String detail,int unread,Runnable action){
            menu(parent,icon,label,detail,unread,true,action);
        }
        protected void menu(LinearLayout parent,int icon,String label,String detail,int unread,boolean divider,Runnable action){
            LinearLayout line=row();line.setPadding(dp(8),dp(4),dp(8),dp(4));line.setMinimumHeight(dp(53));
            ImageView symbol=new ImageView(requireContext());
            symbol.setImageResource(icon);
            symbol.setImageTintList(android.content.res.ColorStateList.valueOf(color(
                    icon==R.drawable.sb_ic_logout?R.color.sb_error:R.color.sb_ink)));
            symbol.setBackground(shape(color(R.color.sb_tint),12));
            symbol.setPadding(dp(6),dp(6),dp(6),dp(6));
            symbol.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            line.addView(symbol,new LinearLayout.LayoutParams(dp(36),dp(36)));
            LinearLayout info=col();info.setPadding(dp(10),0,dp(7),0);
            add(info,text(label,14,label.equals("Đăng xuất")?R.color.sb_error:R.color.sb_ink,true),0);
            if(!detail.isEmpty())add(info,meta(detail),2);
            weight(line,info);
            if(unread>0){TextView dot=tag(""+unread,R.color.sb_paper);dot.setTextColor(WHITE);dot.setBackground(shape(PINK,20));line.addView(dot);}
            ImageView arrow=new ImageView(requireContext());
            arrow.setImageResource(R.drawable.sb_ic_next);
            arrow.setImageTintList(android.content.res.ColorStateList.valueOf(color(R.color.sb_muted)));
            arrow.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            line.addView(arrow,new LinearLayout.LayoutParams(dp(20),dp(20)));
            click(line,0,action);
            add(parent,line,0);
            if(divider){
                View rule=new View(requireContext());rule.setBackgroundColor(color(R.color.sb_stroke));
                parent.addView(rule,new LinearLayout.LayoutParams(-1,dp(1)));
            }
        }
        protected void about(){
            new AlertDialog.Builder(requireContext()).setTitle("Về ShareBox")
                    .setMessage("ShareBox 1.0.0\nChia sẻ tiện ích – Kết nối cộng đồng.")
                    .setPositiveButton("Đóng",null).show();
        }
        protected void logout(){
            confirm("Đăng xuất?","Bạn sẽ trở về màn hình đăng nhập.","Đăng xuất",()->{
                host.authSession().signOut();
            });
        }
        protected View profileAvatar(Profile profile,int size){
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(dp(size),dp(size));
            if(profile.photo!=null){
                ImageView pic=image(Art.CAMERA,profile.photo,false);pic.setPadding(0,0,0,0);
                pic.setScaleType(ImageView.ScaleType.CENTER_CROP);pic.setBackground(shape(color(R.color.sb_tint),100));pic.setClipToOutline(true);
                pic.setLayoutParams(lp);pic.setContentDescription("Ảnh đại diện");return pic;
            }
            TextView p=avatar(initials(profile.name));p.setTextSize(size/3f);p.setLayoutParams(lp);return p;
        }
    }

    public static final class ProfilePage extends AccountPage {
        public ProfilePage(){super(R.layout.screen_profile);}
        @Override protected void render(){
            LinearLayout summary=panel();summary.setBackgroundResource(R.drawable.sb_gradient);
            LinearLayout row=row();row.addView(profileAvatar(state.profile,68));
            LinearLayout words=col();words.setPadding(dp(13),0,0,0);
            for(String label:new String[]{state.profile.name,state.profile.email}){
                TextView t=text(label,label.equals(state.profile.name)?20:12,R.color.sb_paper,label.equals(state.profile.name));
                t.setTextColor(WHITE);add(words,t,4);
            }
            weight(row,words);add(summary,row,0);
            add(summary,RatingView.profile(this,state.profile.rating),6);
            TextView edit=button("Chỉnh sửa hồ sơ",false,()->open(R.id.edit_profile));
            edit.setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.sb_ic_edit,0,0,0);
            TextViewCompat.setCompoundDrawableTintList(edit,android.content.res.ColorStateList.valueOf(color(R.color.sb_ink)));
            add(summary,edit,14);add(frame.content,summary,5);
            LinearLayout menu=panel();menu.setPadding(dp(5),0,dp(5),0);
            menu(menu,R.drawable.sb_ic_package,"Sản phẩm của tôi","",0,()->open(R.id.my_products));
            menu(menu,R.drawable.sb_ic_exchange,"Giao dịch của tôi","",(int)state.transactions.stream().filter(t->t.stage()==Stage.PENDING).count(),()->open(R.id.transactions));
            menu(menu,R.drawable.sb_ic_heart,"Yêu thích","",0,()->open(R.id.wishlist));
            menu(menu,R.drawable.sb_ic_chat,"Chat của tôi","",state.chats.values().stream().mapToInt(c->c.unread).sum(),()->host.openTab(R.id.chats));
            menu(menu,R.drawable.sb_ic_finance,"Tài chính","",0,()->open(R.id.finance));
            menu(menu,R.drawable.sb_ic_bell,"Thông báo","",(int)state.notices.stream().filter(n->!n.read).count(),()->open(R.id.notifications));
            menu(menu,R.drawable.sb_ic_settings,"Cài đặt","",0,()->open(R.id.settings));
            menu(menu,R.drawable.sb_ic_help,"Trợ giúp & hỗ trợ","",0,()->open(R.id.settings,1));
            menu(menu,R.drawable.sb_ic_info,"Về ShareBox","",0,this::about);
            menu(menu,R.drawable.sb_ic_logout,"Đăng xuất","",0,false,this::logout);
            add(frame.content,menu,13);
            TextView version=meta("ShareBox 1.0.0");version.setGravity(Gravity.CENTER);add(frame.content,version,12);
        }
    }

    public static final class Edit extends AccountPage {
        public Edit(){super(R.layout.screen_edit_profile);}

        @Override protected void render(){
            header();
            Profile saved=state.profile;
            LinearLayout portrait=row();
            portrait.setGravity(Gravity.CENTER);
            portrait.addView(profileAvatar(saved,88));
            add(frame.content,portrait,10);

            EditText name=field(frame.content,"Họ và tên","",memory.getString("name",saved.name),
                    InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_CAP_WORDS,1);
            EditText email=field(frame.content,"Email · Đã xác minh","",saved.email,InputType.TYPE_CLASS_TEXT,1);
            email.setKeyListener(null);
            email.setFocusable(false);
            add(frame.content,meta(EMAIL_NOTE),5);
            EditText area=field(frame.content,"Khu vực","Chưa cập nhật",memory.getString("area",saved.area),
                    InputType.TYPE_CLASS_TEXT,1);
            EditText bio=field(frame.content,"Giới thiệu bản thân","Chưa cập nhật",memory.getString("bio",saved.bio),
                    InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_MULTI_LINE,3);
            bio.setFilters(new InputFilter[]{new InputFilter.LengthFilter(150)});
            TextView remaining=meta(bio.length()+"/150");
            remaining.setGravity(Gravity.END);
            add(frame.content,remaining,3);
            TextView feedback=text("",13,R.color.sb_error,true);
            feedback.setVisibility(View.GONE);
            feedback.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
            add(frame.content,feedback,6);
            var profileFrame=frame;
            TextView save=button("Lưu thay đổi",true,()->{});
            frame.footer.setPadding(dp(16),dp(3),dp(16),dp(8));
            add(frame.footer,save,5);
            save.setOnClickListener(v->{
                if(value(name).isEmpty()){
                    name.setError("Vui lòng nhập họ và tên");
                    return;
                }
                if(host.authSession().current().busy)return;
                save.setEnabled(false);
                name.setEnabled(false);
                area.setEnabled(false);
                bio.setEnabled(false);
                feedback.setVisibility(View.GONE);
                keyboardHide(name);
                host.authSession().saveProfile(value(name),value(area),value(bio),(profile,error)->{
                    if(frame!=profileFrame)return;
                    save.setEnabled(true);
                    name.setEnabled(true);
                    area.setEnabled(true);
                    bio.setEnabled(true);
                    if(error!=null){
                        feedback.setText(SupabaseSessionViewModel.errorMessage(error));
                        feedback.setVisibility(View.VISIBLE);
                        return;
                    }
                    memory.clear();
                    shortNote("Đã lưu hồ sơ của bạn");
                    refresh();
                });
            });
            Runnable visibility=()->frame.footer.setVisibility(
                    value(name).equals(saved.name)&&value(area).equals(saved.area)&&value(bio).equals(saved.bio)
                            ?View.GONE:View.VISIBLE);
            watch(name,s->{memory.putString("name",s);visibility.run();});
            watch(area,s->{memory.putString("area",s);visibility.run();});
            watch(bio,s->{memory.putString("bio",s);remaining.setText(s.length()+"/150");visibility.run();});
            visibility.run();
        }
    }

    public static final class Listings extends AccountPage {
        public Listings(){super(R.layout.screen_my_products);}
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
            delete.setTextColor(color(R.color.sb_error));delete.setContentDescription("Xóa tin");action.addView(delete);
            add(card,action,9);return card;
        }
        private void updateStatus(Product p,String success){
            if(ShareBoxViewModel.demo()){vm.listing(p);shortNote(success);refresh();return;}
            vm.saveLiveListing(p,false,true,error->{
                if(frame!=null)shortNote(error==0?success:getString(error));
            });
        }
    }

    public static final class Create extends AccountPage {
        private final ActivityResultLauncher<String> photos=registerForActivityResult(new ActivityResultContracts.GetMultipleContents(),uris->{
            if(frame==null||uris.isEmpty())return;
            ArrayList<String> files=images();
            for(Uri u:uris)if(files.size()<8&&!files.contains(u.toString()))files.add(u.toString());
            memory.putStringArrayList("photos",files);refresh();
        });
        private AlertDialog discardDialog;
        public Create(){super(R.layout.screen_create_product);}
        @Override public void onCreate(Bundle saved){
            super.onCreate(saved);
            requireActivity().getOnBackPressedDispatcher().addCallback(this,new OnBackPressedCallback(true){
                @Override public void handleOnBackPressed(){back();}
            });
        }
        @Override protected void back(){requestLeave(super::back);}
        public void requestLeave(Runnable leave){
            if(!hasUnsavedChanges()){
                leave.run();
                return;
            }
            if(discardDialog!=null)return;
            discardDialog=new AlertDialog.Builder(requireContext())
                    .setTitle(R.string.sb_discard_listing_title)
                    .setMessage(R.string.sb_discard_listing_message)
                    .setNegativeButton(R.string.sb_keep_editing,null)
                    .setPositiveButton(R.string.sb_discard_listing,(dialog,which)->leave.run())
                    .create();
            discardDialog.setOnDismissListener(dialog->discardDialog=null);
            discardDialog.show();
        }
        @Override public void onDestroyView(){
            if(discardDialog!=null)discardDialog.dismiss();
            super.onDestroyView();
        }
        @SuppressLint("AccessibilityFocus")
        private void focusHeadingFromCreateButton(TextView heading){
            View create=host.findViewById(R.id.nav_create);
            if(!create.isAccessibilityFocused())return;
            OneShotPreDrawListener.add(heading,()->{
                if(create.isAccessibilityFocused()&&heading.isShown()){
                    heading.performAccessibilityAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS,null);
                }
            });
        }

        private boolean hasUnsavedChanges(){
            if(memory.getBoolean("saved"))return false;
            Product p=product();
            boolean initiallyFree=p!=null&&p.rate==0;
            boolean free=memory.getBoolean("free",initiallyFree);
            String savedCondition=memory.getString("listing_condition");
            return textChanged("name",p==null?"":p.name)
                    ||textChanged("description",p==null?"":p.description)
                    ||textChanged("area",p==null?state.profile.area:p.location)
                    ||textChanged("quantity",p==null?"1":Integer.toString(p.quantity))
                    ||textChanged("deposit",p==null||p.deposit==0?"":Long.toString(p.deposit))
                    ||free!=initiallyFree
                    ||(!free&&textChanged("price",p==null||p.rate==0?"":Long.toString(p.rate)))
                    ||memory.getInt("category",initialCategory(p))!=initialCategory(p)
                    ||(savedCondition!=null&&!Condition.valueOf(savedCondition).label.equals(p==null?Condition.NEW.label:p.condition))
                    ||!images().equals(p==null?Collections.emptyList():p.images);
        }
        private boolean textChanged(String key,String initial){
            return !memory.getString(key,initial).trim().equals(initial.trim());
        }
        private int initialCategory(Product p){
            String[] categories=ShareBoxViewModel.demo()?CATEGORIES:vm.liveCategories();
            return p==null?0:Math.max(0,Arrays.asList(categories).indexOf(p.category));
        }
        private ArrayList<String> images(){
            ArrayList<String> value=memory.getStringArrayList("photos");
            Product p=product();
            return value!=null?new ArrayList<>(value):new ArrayList<>(p==null?Collections.emptyList():p.images);
        }
        @Override protected void render(){
            Product p=product();
            String title=p==null?screenTitle():"Chỉnh sửa tin";
            TextView heading=header(title);
            ViewCompat.setAccessibilityHeading(heading,true);
            ViewCompat.setAccessibilityPaneTitle(requireView(),title);
            if(p==null)focusHeadingFromCreateButton(heading);
            if(memory.getBoolean("saved")){
                note(frame.content,p==null?"Đăng tin thành công! Tin của bạn đang hiển thị trong Khám phá.":"Đã lưu thay đổi của sản phẩm.",R.color.sb_success);
                footer("Xem sản phẩm của tôi",true,()->open(R.id.my_products));
                return;
            }
            LinearLayout view=frame.content;
            add(view,title("Hình ảnh (tối đa 8 ảnh)"),0);
            gallery(p);
            EditText name=draft(view,"Tên sản phẩm","Ví dụ: Máy ảnh Canon EOS 200D","name",p==null?"":p.name,InputType.TYPE_CLASS_TEXT,1);
            TextView nameError=validationMessage(view,name);
            EditText desc=draft(view,"Mô tả","Tình trạng, phụ kiện đi kèm, lưu ý khi sử dụng…","description",p==null?"":p.description,InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_MULTI_LINE,3);
            String[] categories=ShareBoxViewModel.demo()?CATEGORIES:vm.liveCategories();
            int category=Math.min(memory.getInt("category",initialCategory(p)),Math.max(0,categories.length-1));
            Condition previous=p==null?Condition.NEW:Condition.fromStored(p.condition);
            String savedCondition=memory.getString("listing_condition");
            int condition=savedCondition==null?(previous==null?-1:previous.ordinal()):
                    Condition.valueOf(savedCondition).ordinal();
            add(view,body("Danh mục"),14);
            if(categories.length==0)add(view,meta(getString(R.string.sb_live_category_unavailable)),6);
            else chips(view,categories,category,i->{memory.putInt("category",i);refresh();});
            add(view,body("Tình trạng sản phẩm"),14);
            conditionButtons(view,condition);
            EditText area=draft(view,"Khu vực","Thủ Đức, TP.HCM","area",p==null?state.profile.area:p.location,InputType.TYPE_CLASS_TEXT,1);
            LinearLayout fees=panel();add(fees,title(ShareBoxViewModel.demo()?"Thuê / mượn":"Giá thuê"),0);
            boolean free=ShareBoxViewModel.demo()&&memory.getBoolean("free",p!=null&&p.rate==0);
            Switch type=new Switch(requireContext());type.setText("Cho mượn miễn phí");type.setTextColor(color(R.color.sb_ink));
            type.setMinHeight(dp(48));type.setChecked(free);
            type.setOnCheckedChangeListener((b,v)->{memory.putBoolean("free",v);refresh();});
            if(ShareBoxViewModel.demo())add(fees,type,7);
            if(free)add(fees,text("Miễn phí",15,R.color.sb_success,true),4);
            EditText price=free?null:draft(fees,"Giá thuê mỗi ngày (đ)","250000","price",p==null||p.rate==0?"":""+p.rate,InputType.TYPE_CLASS_NUMBER,1);
            TextView priceError=price==null?null:validationMessage(fees,price);
            EditText deposit=draft(fees,"Tiền đặt cọc (tùy chọn)","Không cần cọc","deposit",p==null||p.deposit==0?"":""+p.deposit,InputType.TYPE_CLASS_NUMBER,1);
            add(fees,meta("Tiền cọc hiển thị riêng, hoàn lại khi trả đồ."),6);
            EditText quantity=ShareBoxViewModel.demo()?draft(fees,"Số lượng","1","quantity",p==null?"1":""+p.quantity,InputType.TYPE_CLASS_NUMBER,1):null;
            TextView quantityError=quantity==null?null:validationMessage(fees,quantity);
            if(price!=null)price.setFilters(new InputFilter[]{new InputFilter.LengthFilter(9)});
            deposit.setFilters(new InputFilter[]{new InputFilter.LengthFilter(9)});
            if(quantity!=null)quantity.setFilters(new InputFilter[]{new InputFilter.LengthFilter(3)});
            add(view,fees,14);
            footer(p==null?"Đăng tin":"Lưu thay đổi",true,()->{
                if(categories.length==0){shortNote(getString(R.string.sb_live_category_unavailable));return;}
                if(memory.getBoolean("saving"))return;
                boolean invalidName=value(name).isEmpty();
                boolean invalidPrice=price!=null&&number(price)<=0;
                boolean invalidQuantity=quantity!=null&&(number(quantity)<=0||number(quantity)>999);
                showValidation(nameError,invalidName?"Vui lòng nhập tên sản phẩm":null);
                if(priceError!=null)showValidation(priceError,invalidPrice?"Nhập giá thuê mỗi ngày":null);
                if(quantityError!=null)showValidation(quantityError,invalidQuantity?"Nhập số lượng từ 1 đến 999":null);
                if(invalidName||invalidPrice||invalidQuantity){
                    EditText first=invalidName?name:invalidPrice?price:quantity;
                    TextView message=invalidName?nameError:invalidPrice?priceError:quantityError;
                    first.requestFocus();
                    message.post(()->{
                        if(message.isAttachedToWindow()){
                            first.requestRectangleOnScreen(new Rect(0,0,first.getWidth(),
                                    first.getHeight()+message.getHeight()+dp(4)),true);
                        }
                    });
                    return;
                }
                Art art=p==null?art(categories[category]):p.art;
                Product result=new Product(p==null?vm.nextProduct():p.id,value(name),art,price==null?0:number(price),number(deposit),
                        value(area).isEmpty()?state.profile.area:value(area),quantity==null?1:(int)number(quantity),p==null?state.profile.name:p.owner,
                        categories[category],p!=null&&savedCondition==null?p.condition:CONDITIONS[condition].label,
                        value(desc),true,p==null?Status.ACTIVE:p.status,
                        p==null?(ShareBoxViewModel.demo()?DEMO:LocalDate.now()):p.posted,p==null?0:p.goodReviews,p==null?0:p.rentals,images(),p==null?"":p.note);
                keyboardHide(name);
                if(ShareBoxViewModel.demo()){vm.listing(result);memory.putBoolean("saved",true);refresh();return;}
                memory.putBoolean("saving",true);
                vm.saveLiveListing(result,p==null,false,error->{
                    memory.remove("saving");
                    if(frame==null)return;
                    if(error!=0){shortNote(getString(error));return;}
                    memory.putBoolean("saved",true);refresh();
                });
            });
        }
        private void conditionButtons(LinearLayout parent,int selected){
            int gap=dp(8);
            LinearLayout options=new LinearLayout(requireContext()){
                @Override protected void onMeasure(int widthSpec,int heightSpec){
                    int gaps=gap*(getChildCount()-1);
                    int width=Math.max(0,(View.MeasureSpec.getSize(widthSpec)-gaps)/getChildCount());
                    for(int i=0;i<getChildCount();i++)getChildAt(i).getLayoutParams().width=width;
                    super.onMeasure(widthSpec,heightSpec);
                }
            };
            options.setGravity(Gravity.CENTER);
            for(int i=0;i<CONDITIONS.length;i++){
                Condition condition=CONDITIONS[i];
                TextView choice=chip(CONDITION_LABELS[i],i==selected,()->{
                    memory.putString("listing_condition",condition.name());
                    refresh();
                });
                choice.setSelected(i==selected);
                LinearLayout.LayoutParams size=new LinearLayout.LayoutParams(0,-1);
                if(i>0)size.setMarginStart(gap);
                options.addView(choice,size);
            }
            add(parent,options,8);
        }
        private TextView validationMessage(LinearLayout parent,EditText field){
            TextView message=text("",12,R.color.sb_error,false);
            message.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
            message.setVisibility(View.GONE);
            add(parent,message,4);
            watch(field,value->showValidation(message,null));
            return message;
        }
        private void showValidation(TextView message,String error){
            message.setText(error);
            message.setVisibility(error==null?View.GONE:View.VISIBLE);
        }
        private EditText draft(LinearLayout parent,String label,String hint,String key,String fallback,int input,int lines){
            EditText field=field(parent,label,hint,memory.getString(key,fallback),input,lines);
            watch(field,s->memory.putString(key,s));return field;
        }
        private Art art(String category){
            switch(category){
                case "Laptop":case "Điện thoại":return Art.LAPTOP;
                case "Đồ gia dụng":case "Dụng cụ":return Art.DRILL;
                case "Thể thao":return Art.BIKE;
                case "Sách":return Art.BOOK;
                case "Nội thất":return Art.CHAIR;
                default:return Art.CAMERA;
            }
        }
        private void gallery(Product p){
            ArrayList<String> photos=images();
            HorizontalScrollView scroll=new HorizontalScrollView(requireContext());scroll.setHorizontalScrollBarEnabled(false);
            LinearLayout row=row();
            if(photos.size()<8){
                View addImage=getLayoutInflater().inflate(R.layout.component_listing_add_image,row,false);
                click(addImage,R.drawable.sb_card,()->this.photos.launch("image/*"));
                row.addView(addImage);
            }
            if(photos.isEmpty()&&p==null){
                addPhoto(row,Art.CAMERA,null,"Ảnh bìa (mẫu)",null);
                addPhoto(row,Art.LAPTOP,null,"Ảnh minh họa",null);
            }
            for(int i=0;i<photos.size();i++){
                final int index=i;
                addPhoto(row,p==null?Art.CAMERA:p.art,photos.get(i),i==0?"Ảnh bìa":"Ảnh "+(i+1),()->{
                    choose("Ảnh sản phẩm",new String[]{"Đặt làm ảnh bìa","Xóa ảnh"},choice->{
                        String selected=photos.remove(index);
                        if(choice==0)photos.add(0,selected);
                        memory.putStringArrayList("photos",photos);refresh();
                    });
                });
            }
            scroll.addView(row);add(frame.content,scroll,6);
        }
        private void addPhoto(LinearLayout row,Art art,String uri,String label,Runnable action){
            FrameLayout thumbnail=new FrameLayout(requireContext());
            ImageView img=image(art,uri,false);img.setContentDescription(label);
            thumbnail.addView(img,new FrameLayout.LayoutParams(-1,-1));
            TextView tag=tag(label,R.color.sb_accent);
            thumbnail.addView(tag,new FrameLayout.LayoutParams(-2,-2,Gravity.BOTTOM|Gravity.START));
            if(action!=null)thumbnail.setOnClickListener(v->action.run());
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(dp(86),dp(82));lp.leftMargin=dp(8);row.addView(thumbnail,lp);
        }
    }

    public static final class Finance extends AccountPage {
        public Finance(){super(R.layout.screen_finance);}
        @Override protected void render(){
            header();
            int period=memory.getInt("period"),filter=memory.getInt("filter");
            chips(frame.content,new String[]{"Tháng này","Quý này","Năm nay"},period,i->{memory.putInt("period",i);refresh();});
            if(!ShareBoxViewModel.demo()){
                LocalDate today=LocalDate.now();
                LocalDate start=period==0?today.withDayOfMonth(1):period==1
                        ?LocalDate.of(today.getYear(),(today.getMonthValue()-1)/3*3+1,1):today.withDayOfYear(1);
                List<Entry> rows=state.entries.stream().filter(e->!e.date.isBefore(start)).collect(Collectors.toList());
                add(frame.content,title("Lịch sử"),15);
                if(rows.isEmpty())empty(frame.content,"▣","Chưa có dữ liệu","Lịch sử sẽ xuất hiện khi có giao dịch phù hợp.","",null);
                else embedded(frame.content,rows,1,this::entryRow);
                add(frame.content,meta("ShareBox không giữ hay chuyển tiền."),10);
                return;
            }
            LocalDate from=period==0?DEMO.withDayOfMonth(1):period==1?LocalDate.of(DEMO.getYear(),10,1):DEMO.withDayOfYear(1);
            List<Entry> entries=state.entries.stream().filter(e->!e.date.isBefore(from)).sorted(Comparator.comparing((Entry e)->e.date).reversed()).collect(Collectors.toList());
            long income=sum(entries,EntryType.INCOME), expense=-sum(entries,EntryType.EXPENSE);
            LinearLayout balance=panel();balance.setBackgroundResource(R.drawable.sb_gradient);
            LinearLayout row=row();weight(row,whiteTotal("↗  Tổng thu",money(income)));weight(row,whiteTotal("↙  Tổng chi",money(expense)));
            add(balance,row,0);add(balance,whiteTotal("Chênh lệch thu – chi",(income>=expense?"+":"")+money(income-expense)),13);
            add(frame.content,balance,12);
            add(frame.content,title("Tiền cọc"),13);add(frame.content,meta("Tách riêng, không tính là thu nhập"),4);
            LinearLayout totals=row();
            addDeposit(totals,deposit("Đang giữ",money(sum(entries,EntryType.HELD)),R.color.sb_warning));
            addDeposit(totals,deposit("Đã hoàn",money(-sum(entries,EntryType.REFUND)),R.color.sb_success));
            addDeposit(totals,deposit("Khấu trừ",money(-sum(entries,EntryType.DEDUCTION)),R.color.sb_error));
            add(frame.content,totals,12);
            chart();
            add(frame.content,title("Lịch sử"),15);
            String[] labels={"Tất cả","Thu","Chi","Cọc"};
            TextView[] historyButtons=new TextView[labels.length];
            for(int i=0;i<labels.length;i++){
                int index=i;
                historyButtons[i]=chip(labels[i],i==filter,()->{memory.putInt("filter",index);refresh();});
                historyButtons[i].setSelected(i==filter);
            }
            equalWidthOptions(frame.content,dp(getResources().getConfiguration().screenWidthDp)
                    -frame.content.getPaddingStart()-frame.content.getPaddingEnd(),6,historyButtons);
            List<Entry> history=entries.stream().filter(e->filter==0||
                    (filter==1&&e.type==EntryType.INCOME)||(filter==2&&e.type==EntryType.EXPENSE)||(filter==3&&e.type.deposit())).collect(Collectors.toList());
            if(history.isEmpty())empty(frame.content,"▣","Chưa có dữ liệu","Lịch sử sẽ xuất hiện khi có giao dịch phù hợp.","",null);
            else embedded(frame.content,history,1,this::entryRow);
            add(frame.content,meta("Đây là sổ theo dõi thu chi, không phải ví điện tử. ShareBox không giữ hay chuyển tiền."),10);
        }
        private long sum(List<Entry> rows,EntryType type){return rows.stream().filter(e->e.type==type).mapToLong(e->e.amount).sum();}
        private LinearLayout whiteTotal(String caption,String money){
            LinearLayout col=col();TextView name=meta(caption);name.setTextColor(0xffe0eaff);add(col,name,0);
            TextView amount=title(money);amount.setTextColor(WHITE);add(col,amount,4);return col;
        }
        private void addDeposit(LinearLayout totals,View card){
            LinearLayout.LayoutParams size=new LinearLayout.LayoutParams(0,-2,1);
            if(totals.getChildCount()>0)size.setMarginStart(dp(6));
            totals.addView(card,size);
        }
        private View deposit(String title,String value,int tone){
            LinearLayout card=panel();card.setPadding(dp(9),dp(10),dp(6),dp(10));add(card,meta(title),0);add(card,text(value,14,tone,true),5);return card;
        }
        private void chart(){
            LinearLayout box=panel();add(box,title("Thu chi theo tháng"),0);add(box,meta("Triệu đồng"),5);
            LinearLayout data=row();data.setGravity(Gravity.BOTTOM);
            long max=1;
            long[] in=new long[6],out=new long[6];
            for(int i=0;i<6;i++){
                final int month=DEMO.minusMonths(6-i).getMonthValue();
                List<Entry> m=state.entries.stream().filter(e->e.date.getMonthValue()==month&&e.date.getYear()==DEMO.getYear()).collect(Collectors.toList());
                in[i]=sum(m,EntryType.INCOME);out[i]=-sum(m,EntryType.EXPENSE);max=Math.max(max,Math.max(in[i],out[i]));
            }
            for(int i=0;i<6;i++){
                LinearLayout m=col();m.setGravity(Gravity.CENTER_HORIZONTAL);
                LinearLayout bars=row();bars.setGravity(Gravity.CENTER_HORIZONTAL|Gravity.BOTTOM);
                bar(bars,in[i],max,0xff265de6,"Thu");bar(bars,out[i],max,0xffad8a55,"Chi");
                m.addView(bars,new LinearLayout.LayoutParams(-1,dp(118)));
                TextView label=meta("T"+DEMO.minusMonths(6-i).getMonthValue());label.setGravity(Gravity.CENTER);add(m,label,6);
                weight(data,m);
            }
            add(box,data,8);add(box,meta("● Thu     ● Chi"),10);add(frame.content,box,13);
        }
        private void bar(LinearLayout col,long value,long max,int color,String label){
            View bar=new View(requireContext());bar.setBackground(shape(color,4));bar.setContentDescription(label+" "+money(value));
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(dp(11),dp(Math.max(2,value*108f/max)));lp.leftMargin=dp(3);col.addView(bar,lp);
        }
        private View entryRow(Entry e){
            LinearLayout card=panel(),row=row();
            LinearLayout text=col();add(text,body(e.title),0);add(text,meta(date(e.date)+" · "+e.sourceType),4);weight(row,text);
            row.addView(text((e.amount>=0?"+":"")+money(e.amount),13,e.amount>=0?R.color.sb_success:R.color.sb_warning,true));
            add(card,row,0);return card;
        }
    }

    public static final class Notices extends AccountPage {
        public Notices(){super(R.layout.screen_notifications);}
        @Override protected void render(){
            header();
            ImageButton read=icon(R.drawable.sb_ic_mark_read,getString(R.string.sb_mark_notifications_read),()->{
                vm.markNotifications(null);
                if(ShareBoxViewModel.demo()){shortNote("Đã đánh dấu tất cả đã đọc");refresh();}
            });
            frame.header.addView(read);
            int filter=memory.getInt("filter");
            String[] labels=new String[NoticeType.values().length+1];
            labels[0]=label("Tất cả",state.notices.stream().filter(n->!n.read).count());
            for(NoticeType t:NoticeType.values())labels[t.ordinal()+1]=label(t.label,state.notices.stream().filter(n->!n.read&&n.type==t).count());
            frame.above.setPadding(dp(16),0,dp(16),dp(5));
            chips(frame.above,labels,filter,i->{memory.putInt("filter",i);refresh();});
            List<Notice> rows=state.notices.stream().filter(n->filter==0||n.type.ordinal()+1==filter).collect(Collectors.toList());
            if(rows.isEmpty())empty(frame.content,"♧","Chưa có thông báo","Thông báo về tin nhắn và giao dịch sẽ xuất hiện ở đây.","",null);
            else pageList(rows,1,this::card);
        }
        private String label(String text,long unread){return text+(unread>0?"  "+unread:"");}
        private View card(Notice n){
            int bg=n.read?R.drawable.sb_card:R.drawable.sb_tint;
            LinearLayout card=panel();LinearLayout title=row();
            weight(title,text(n.title,14,R.color.sb_ink,true));
            title.addView(meta(n.time));
            if(!n.read){
                View dot=new View(requireContext());
                dot.setBackground(shape(color(R.color.sb_error),10));
                dot.setContentDescription(getString(R.string.sb_notification_unread));
                dot.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
                LinearLayout.LayoutParams size=new LinearLayout.LayoutParams(dp(9),dp(9));
                size.setMarginStart(dp(6));
                title.addView(dot,size);
            }
            add(card,title,0);add(card,meta(n.body),6);
            if(!ShareBoxViewModel.demo()){
                click(card,bg,()->{
                    vm.markNotifications(n);
                    if(n.type==NoticeType.CHAT&&state.chats.containsKey(n.target))open(R.id.chat,n.target);
                    else if(vm.liveRentals.containsKey(n.target))open(n.type==NoticeType.PAYMENT?R.id.payment:R.id.tx_detail,n.target);
                });
                return card;
            }
            String action=n.type==NoticeType.CHAT?"Mở cuộc trò chuyện":n.type==NoticeType.PAYMENT?"Xem thanh toán":n.type==NoticeType.REQUEST?"Xem yêu cầu":"Xem giao dịch";
            add(card,text(action,12,R.color.sb_accent,true),7);
            click(card,bg,()->{
                vm.markNotifications(n);
                switch(n.type){
                    case CHAT:Product p=state.product(n.target);if(p!=null)openChat(p);break;
                    case REQUEST:open(R.id.transactions);break;
                    case PAYMENT:Bundle b=new Bundle();b.putInt("id",n.target);b.putBoolean("notice",true);host.open(R.id.payment,b);break;
                    default:open(R.id.tx_detail,n.target);
                }
            });
            return card;
        }
    }

    public static final class Settings extends AccountPage {
        public Settings(){super(R.layout.screen_settings);}
        @Override protected void render(){
            header();
            section("GIAO DIỆN",p->{
                switchRow(p,"Chế độ tối","Giao diện sáng / tối",state.dark,host::dark);
                switchRow(p,getString(R.string.sb_ai_home_setting),getString(R.string.sb_ai_home_description),
                        host.showsHomeAiShortcut(),host::setHomeAiShortcut);
            });
            section("TÀI KHOẢN",p->{
                menu(p,R.drawable.sb_ic_profile,"Thông tin tài khoản","",0,()->open(R.id.edit_profile));
                menu(p,R.drawable.sb_ic_lock,"Đổi mật khẩu","",0,this::changePassword);
                menu(p,R.drawable.sb_ic_pin,"Khu vực",state.profile.area+" · Mặc định",0,false,()->open(R.id.edit_profile));
            });
            section("THÔNG BÁO",p->{
                for(String name:new String[]{"Tin nhắn mới","Yêu cầu & trạng thái giao dịch","Xác nhận thanh toán","Nhắc bàn giao và trả đồ"})pref(p,name,"");
            });
            section("QUYỀN RIÊNG TƯ",p->{
                pref(p,"Hiển thị số điện thoại","Chỉ hiện với người đã có giao dịch");
                menu(p,R.drawable.sb_ic_shield,"Quản lý quyền riêng tư","",0,false,this::privacy);
            });
            section("HỖ TRỢ",p->{
                menu(p,R.drawable.sb_ic_help,"Trung tâm trợ giúp","",0,this::help);
                menu(p,R.drawable.sb_ic_flag,"Báo cáo sự cố","",0,this::report);
                menu(p,R.drawable.sb_ic_info,"Về ShareBox","Phiên bản 1.0.0",0,this::about);
                menu(p,R.drawable.sb_ic_list,"Trạng thái danh sách","",0,false,()->open(R.id.states));
            });
            add(frame.content,button("Đăng xuất",false,this::logout),15);
            if(itemId()!=0&&!memory.getBoolean("opened")){
                memory.putBoolean("opened",true);
                frame.content.post(()->{if(frame!=null){if(itemId()==1)help();else about();}});
            }
        }
        private void section(String title,java.util.function.Consumer<LinearLayout> content){
            add(frame.content,meta(title),12);
            LinearLayout section=panel();section.setPadding(dp(6),dp(3),dp(6),dp(3));
            content.accept(section);add(frame.content,section,6);
        }
        private void pref(LinearLayout card,String name,String description){
            switchRow(card,name,description,state.preferences.getOrDefault(name,false),on->{state.preferences.put(name,on);vm.changed();});
        }
        private void switchRow(LinearLayout card,String name,String description,boolean enabled,java.util.function.Consumer<Boolean> change){
            LinearLayout line=row();line.setPadding(dp(9),0,dp(9),0);line.setMinimumHeight(dp(54));
            LinearLayout text=col();add(text,body(name),0);if(!description.isEmpty())add(text,meta(description),3);weight(line,text);
            androidx.appcompat.widget.SwitchCompat toggle=new androidx.appcompat.widget.SwitchCompat(requireContext());
            toggle.setContentDescription(name);toggle.setChecked(enabled);toggle.setMinHeight(dp(48));
            toggle.setOnCheckedChangeListener((button,on)->change.accept(on));line.addView(toggle);
            add(card,line,0);
        }
        private LinearLayout dialogBody(){
            LinearLayout v=col();v.setPadding(dp(16),0,dp(16),dp(12));return v;
        }
        private void help(){
            String[] questions={"Thuê hoặc mượn đồ","Thanh toán và đặt cọc","Bàn giao và hoàn trả"};
            String[] answers={"Tìm sản phẩm, chat với chủ đồ và gửi yêu cầu khi đã thống nhất.",
                    EXTERNAL_PAYMENT,"Hai bên cần xác nhận bàn giao và xác nhận trả đồ. Nếu không thống nhất, báo tranh chấp trong chi tiết giao dịch."};
            choose("Trung tâm trợ giúp",questions,i->new AlertDialog.Builder(requireContext()).setTitle(questions[i])
                    .setMessage(answers[i]).setPositiveButton("Đóng",null).show());
        }
        private void report(){
            LinearLayout v=dialogBody();EditText input=field(v,"Mô tả sự cố","Nhập nội dung","",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_MULTI_LINE,3);
            validatedDialog("Báo cáo sự cố",v,"Gửi",()->{
                if(value(input).isEmpty()){input.setError("Vui lòng nhập mô tả");return false;}
                state.reports.add(value(input));vm.changed();shortNote("Đã gửi báo cáo mẫu");return true;
            });
        }
        private void changePassword(){
            LinearLayout v=dialogBody();
            EditText old=maskedPasswordField(v,"Mật khẩu hiện tại","Tối thiểu 6 ký tự");
            EditText next=maskedPasswordField(v,"Mật khẩu mới","Tối thiểu 6 ký tự");
            EditText again=maskedPasswordField(v,"Xác nhận mật khẩu","Nhập lại mật khẩu mới");

            AlertDialog dialog=new AlertDialog.Builder(requireContext()).setTitle("Đổi mật khẩu")
                    .setView(v).setPositiveButton("Lưu",null).setNegativeButton("Hủy",null).create();
            dialog.setOnShowListener(unused->dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(save->{
                String current=old.getText().toString(), password=next.getText().toString();
                if(current.length()<6){old.setError(getString(R.string.sb_auth_weak_password));return;}
                if(password.length()<6){next.setError(getString(R.string.sb_auth_weak_password));return;}
                if(!password.equals(again.getText().toString())){again.setError("Mật khẩu xác nhận không khớp");return;}
                save.setEnabled(false);
                host.authSession().changePassword(current,password,(ignored,error)->{
                    if(!dialog.isShowing()||!isAdded()||frame==null)return;
                    save.setEnabled(true);
                    if(error==null){
                        dialog.dismiss();
                        shortNote(getString(R.string.sb_auth_password_changed));
                    }else old.setError(getString(SupabaseSessionViewModel.errorMessage(error)));
                });
            }));
            dialog.show();
        }
        private EditText maskedPasswordField(LinearLayout parent,String label,String hint){
            int inputType=InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD;
            EditText input=field(parent,label,hint,"",inputType,1);
            // field() sets single-line mode, which can replace the password transformation.
            input.setTransformationMethod(PasswordTransformationMethod.getInstance());
            input.setSaveEnabled(false);
            return input;
        }
        private void privacy(){
            LinearLayout v=dialogBody();
            add(v,meta("Số điện thoại chỉ có thể xem với người đã có giao dịch."),5);
            pref(v,"Hiển thị số điện thoại","");
            if(!state.blocked.isEmpty()){
                add(v,title("Người dùng bị chặn"),9);
                for(String name:new ArrayList<>(state.blocked)){
                    add(v,button("Bỏ chặn "+name,false,()->{state.blocked.remove(name);vm.changed();shortNote("Đã bỏ chặn");}),4);
                }
            }
            new AlertDialog.Builder(requireContext()).setTitle("Quản lý quyền riêng tư").setView(v).setPositiveButton("Đóng",null).show();
        }
        private void validatedDialog(String title,LinearLayout view,String action,java.util.function.BooleanSupplier save){
            AlertDialog dialog=new AlertDialog.Builder(requireContext()).setTitle(title).setView(view)
                    .setNegativeButton("Hủy",null).setPositiveButton(action,null).create();
            dialog.setOnShowListener(d->dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{if(save.getAsBoolean())dialog.dismiss();}));
            dialog.show();
        }
    }
}
