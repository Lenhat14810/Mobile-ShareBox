package com.example.shareboxapp.ui;

import android.content.res.ColorStateList;
import android.graphics.drawable.InsetDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.*;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AlertDialog;
import com.example.shareboxapp.R;
import com.example.shareboxapp.databinding.ComponentComposerBinding;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import static com.example.shareboxapp.data.Models.*;

public final class ChatPages {
    private ChatPages(){}

    private abstract static class ConversationPage extends Page {
        ConversationPage(int layout){super(layout);}
        protected void options(Conversation chat,Runnable after){
            Product p=state.product(chat.productId);
            if(p==null)return;
            boolean read=chat.unread==0, blocked=vm.blocked(p);
            choose("Tùy chọn cuộc trò chuyện",new String[]{
                    read?"Đánh dấu chưa đọc":"Đánh dấu đã đọc",chat.muted?"Bật thông báo":"Tắt thông báo",
                    blocked?"Bỏ chặn người dùng":"Chặn người dùng",
                    chat.archived?"Bỏ lưu trữ đoạn chat":"Lưu trữ đoạn chat","Xóa đoạn chat"
            },option->{
                switch(option){
                    case 0:chat.unread=read?1:0;vm.changed();shortNote(read?"Đã đánh dấu chưa đọc":"Đã đánh dấu đã đọc");after.run();break;
                    case 1:chat.muted=!chat.muted;vm.changed();after.run();break;
                    case 2:
                        if(blocked){state.blocked.remove(p.owner);vm.changed();after.run();}
                        else confirm("Chặn "+chat.name+"?","Họ sẽ không thể nhắn tin hay gửi yêu cầu thuê / mượn cho bạn.","Chặn",()->{
                            state.blocked.add(p.owner);vm.changed();after.run();
                        });
                        break;
                    case 3:chat.archived=!chat.archived;vm.changed();after.run();break;
                    case 4:
                        confirm("Xóa toàn bộ đoạn chat với "+chat.name+"?","Hành động này không thể hoàn tác.","Xóa",()->{
                            state.chats.remove(chat.productId);vm.changed();
                            if(this instanceof Chat)back();else after.run();
                        });
                        break;
                    default:break;
                }
            });
        }
        protected View bubble(Message message){
            LinearLayout outside=col();outside.setGravity(message.mine?Gravity.END:Gravity.START);
            LinearLayout inside=col();
            inside.setPadding(dp(12),dp(9),dp(12),dp(9));
            inside.setBackgroundResource(message.mine?R.drawable.sb_blue:R.drawable.sb_card);
            if(message.uri!=null||message.art!=null||message.qr){
                Art art=message.art==null?Art.CAMERA:message.art;
                ImageView image=image(art,message.uri,false);
                if(message.qr&&message.uri==null)image.setImageResource(R.drawable.sb_ic_qr);
                inside.addView(image,new LinearLayout.LayoutParams(-1,dp(message.qr?120:155)));
                add(inside,text(message.qr?QR_NOTE:"Ảnh máy thực tế",12,message.mine?R.color.sb_paper:R.color.sb_ink,false),4);
                if(message.mine)((TextView)inside.getChildAt(1)).setTextColor(WHITE);
                image.setContentDescription(message.qr?"Xem mã QR":"Xem ảnh máy thực tế");
                image.setOnClickListener(v->preview(message));
            }else{
                TextView text=body(message.text);
                if(message.mine)text.setTextColor(WHITE);
                add(inside,text,0);
            }
            int max=getResources().getConfiguration().screenWidthDp;
            outside.addView(inside,new LinearLayout.LayoutParams(dp(Math.min(310,Math.max(195,max-100))),-2));
            add(outside,meta(message.time+(message.mine?"  ✓✓":"")),4);
            return outside;
        }
        protected void preview(Message m){
            LinearLayout body=col();body.setPadding(dp(16),0,dp(16),dp(10));
            ImageView large=image(m.art==null?Art.CAMERA:m.art,m.uri,true);
            if(m.qr&&m.uri==null)large.setImageResource(R.drawable.sb_ic_qr);
            body.addView(large,new LinearLayout.LayoutParams(-1,dp(260)));
            if(m.qr)note(body,QR_NOTE,R.color.sb_warning);
            new AlertDialog.Builder(requireContext()).setTitle(m.qr?"Mã QR do người dùng cung cấp":"Ảnh máy thực tế")
                    .setView(body).setPositiveButton("Đóng",null).show();
        }
        protected void compose(LinearLayout bar,boolean assistant,Consumer<String> send,Runnable attach,Runnable qr){
            ComponentComposerBinding composer=ComponentComposerBinding.inflate(getLayoutInflater(),bar,false);
            composer.pickImage.setVisibility(attach==null?View.GONE:View.VISIBLE);
            composer.pickQr.setVisibility(qr==null?View.GONE:View.VISIBLE);
            if(attach!=null)composer.pickImage.setOnClickListener(v->attach.run());
            if(qr!=null)composer.pickQr.setOnClickListener(v->qr.run());
            EditText input=composer.messageInput;
            input.setHint(assistant?R.string.sb_assistant_message_hint:R.string.sb_message_hint);
            Runnable action=()->{String text=value(input);if(!text.isEmpty()){send.accept(text);input.setText("");}};
            input.setOnEditorActionListener((t,id,event)->{if(id==EditorInfo.IME_ACTION_SEND){action.run();return true;}return false;});
            composer.sendMessage.setOnClickListener(v->action.run());
            add(bar,composer.getRoot(),2);
        }
        protected void scrollLatest(int count){if(count>0)frame.items.post(()->{if(frame!=null)frame.items.scrollToPosition(count-1);});}
    }

    public static final class Inbox extends ConversationPage{
        private LinearLayout heading;
        public Inbox(){super(R.layout.screen_chats);}
        @Override public void onResume(){
            super.onResume();
            if(frame==null)return;
            var adapter=frame.items.getAdapter();
            if(adapter!=null)adapter.notifyItemRangeChanged(0,adapter.getItemCount());
        }
        @Override protected void render(){
            frame.above.setPadding(dp(16),dp(16),dp(16),dp(5));
            LinearLayout ai=panel();ai.setBackgroundResource(R.drawable.sb_gradient);
            TextView name=title("✧   ShareBox AI");name.setTextColor(WHITE);add(ai,name,0);
            TextView assistant=meta("Trợ lý tự động – tìm đồ, so sánh giá thuê");assistant.setTextColor(0xffe5edff);add(ai,assistant,5);
            click(ai,R.drawable.sb_gradient,()->open(R.id.ai_chat));add(frame.above,ai,0);
            space(frame.above,12);
            searchBar(frame.above,"Tìm cuộc trò chuyện",memory.getString("query",""),s->{memory.putString("query",s);update();},null);
            heading=row();add(frame.above,heading,6);update();
        }
        private void update(){
            boolean archived=memory.getBoolean("archived");
            String q=search(memory.getString("query",""));
            List<Conversation> data=state.chats.values().stream().filter(c->{
                Product p=state.product(c.productId);
                return c.archived==archived&&search(c.name+" "+(p==null?"":p.name)).contains(q);
            }).collect(Collectors.toList());
            heading.removeAllViews();weight(heading,title(archived?"Đã lưu trữ":"Chat"));
            long count=state.chats.values().stream().filter(c->c.archived).count();
            if(archived||count>0)heading.addView(button(archived?"Quay lại Chat":"Đã lưu trữ ("+count+")",false,()->{
                memory.putBoolean("archived",!archived);update();
            }));
            frame.content.removeAllViews();
            if(data.isEmpty()){
                frame.items.setVisibility(View.GONE);frame.scroll.setVisibility(View.VISIBLE);
                empty(frame.content,"◇",archived?"Chưa có đoạn chat lưu trữ":"Chưa có cuộc trò chuyện",
                        archived?"Đoạn chat lưu trữ sẽ xuất hiện tại đây.":"Chat với chủ đồ từ trang chi tiết sản phẩm để bắt đầu.",
                        "Khám phá",archived?null:()->host.openTab(R.id.explore));
            }else pageList(data,1,this::conversationCard);
        }
        private View conversationCard(Conversation c){
            Product product=state.product(c.productId);Message latest=c.latest();
            boolean blocked=product!=null&&vm.blocked(product);
            LinearLayout panel=panel(), row=row();
            panel.setPaddingRelative(dp(10),dp(3),dp(10),dp(3));
            FrameLayout avatarFrame=new FrameLayout(requireContext());
            TextView participant=avatar(c.initials);
            participant.setBackground(shape(color(R.color.sb_inbox_avatar_surface),100));
            participant.setTextColor(color(R.color.sb_inbox_avatar_ink));
            avatarFrame.addView(participant,new FrameLayout.LayoutParams(participant.getLayoutParams()));
            if(c.presence!=null&&c.presence.online){
                View online=new View(requireContext());
                online.setBackground(shape(color(R.color.sb_success),10));
                online.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
                avatarFrame.addView(online,new FrameLayout.LayoutParams(dp(10),dp(10),Gravity.BOTTOM|Gravity.END));
            }
            row.addView(avatarFrame);
            LinearLayout words=col();
            words.setPaddingRelative(dp(8),0,0,0);
            LinearLayout actions=row();
            boolean unread=c.unread>0;
            TextView name=text(c.name,14,R.color.sb_ink,unread);
            TextView preview=text(blocked?"Bạn đã chặn người dùng này":(latest.mine?"Bạn: ":"")+latest.text,
                    12,blocked?R.color.sb_error:R.color.sb_muted,unread);
            preview.setLineSpacing(0,1f);
            LinearLayout.LayoutParams previewSize=inboxTextSize(preview,-1,0,2,0);
            LinearLayout.LayoutParams nameSize=inboxTextSize(name,-2,0,1,0);
            // Keep the original name slot so the avatar and the rows below it stay in place.
            nameSize.height=Math.max(previewSize.height,name.getLineHeight()+dp(6));
            name.setTextSize(15);
            name.setPaddingRelative(0,Math.min(dp(8),Math.max(0,nameSize.height-name.getLineHeight())),0,0);
            name.setGravity(Gravity.CENTER_VERTICAL);
            words.addView(name,nameSize);
            String activity=activityLabel(c.presence,Instant.now());
            if(activity!=null)add(words,meta(activity),0);

            TextView listing=meta("◇  "+(product==null?"Sản phẩm":product.name)+(c.muted?"  ·  Đã tắt thông báo":""));
            listing.setPaddingRelative(0,0,dp(4),0);
            actions.addView(listing,inboxTextSize(listing,0,1,1,0));
            TextView timestamp=meta(latest.time);
            timestamp.setSingleLine(true);
            LinearLayout.LayoutParams timeSize=new LinearLayout.LayoutParams(-2,-2);
            timeSize.setMarginEnd(dp(3));
            actions.addView(timestamp,timeSize);

            if(unread){
                TextView badge=text(ShareBoxViewModel.demo()?(c.unread>99?"99+":Integer.toString(c.unread)):"",10,R.color.sb_paper,true);
                badge.setTextColor(WHITE);
                badge.setGravity(Gravity.CENTER);
                badge.setMaxLines(1);
                badge.setAutoSizeTextTypeUniformWithConfiguration(8,10,1,android.util.TypedValue.COMPLEX_UNIT_SP);
                badge.setBackgroundResource(R.drawable.sb_unread_badge);
                badge.setContentDescription(ShareBoxViewModel.demo()?getResources().getQuantityString(
                        R.plurals.sb_conversation_unread,c.unread,c.unread):getString(R.string.sb_notification_unread));
                int badgeSide=getResources().getDimensionPixelSize(R.dimen.sb_inbox_badge);
                LinearLayout.LayoutParams badgeSize=new LinearLayout.LayoutParams(badgeSide,badgeSide);
                badgeSize.setMarginStart(dp(4));
                actions.addView(badge,badgeSize);
            }

            ImageButton menu=icon(R.drawable.sb_ic_more,getString(R.string.sb_conversation_options,c.name),
                    false,()->options(c,this::update));
            RippleDrawable indicator=new RippleDrawable(ColorStateList.valueOf(color(R.color.sb_stroke)),
                    shape(color(unread?R.color.sb_paper:R.color.sb_tint),18),null);
            int menuInset=getResources().getDimensionPixelSize(R.dimen.sb_inbox_menu_inset);
            menu.setBackground(new InsetDrawable(indicator,menuInset));
            menu.setPadding(dp(13),dp(13),dp(13),dp(13));
            if(ShareBoxViewModel.demo())actions.addView(menu);
            add(words,actions,0);
            words.addView(preview,previewSize);
            weight(row,words);
            add(panel,row,0);
            click(panel,unread?R.drawable.sb_tint:R.drawable.sb_card,()->{
                if(ShareBoxViewModel.demo()&&product!=null)openChat(product);
                else open(R.id.chat,c.id);
            });
            return panel;
        }

        private String activityLabel(Presence presence,Instant now){
            if(presence==null)return null;
            if(presence.online)return getString(R.string.sb_presence_online);
            Instant lastActive=presence.lastActive;
            if(lastActive==null||lastActive.isAfter(now))return null;
            Duration elapsed=Duration.between(lastActive,now);
            if(elapsed.toMinutes()==0)return getString(R.string.sb_presence_recent);
            if(elapsed.toHours()==0){
                int minutes=(int)elapsed.toMinutes();
                return getResources().getQuantityString(R.plurals.sb_presence_minutes,minutes,minutes);
            }
            ZoneId zone=ZoneId.systemDefault();
            LocalDate today=now.atZone(zone).toLocalDate();
            if(lastActive.atZone(zone).toLocalDate().equals(today.minusDays(1)))
                return getString(R.string.sb_presence_yesterday);
            if(elapsed.toDays()==0){
                int hours=(int)elapsed.toHours();
                return getResources().getQuantityString(R.plurals.sb_presence_hours,hours,hours);
            }
            long days=elapsed.toDays();
            return getResources().getQuantityString(R.plurals.sb_presence_days,(int)Math.min(days,Integer.MAX_VALUE),days);
        }

        private LinearLayout.LayoutParams inboxTextSize(TextView text,int width,float weight,int lines,int top){
            text.setMaxLines(lines);
            text.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams size=new LinearLayout.LayoutParams(width,text.getLineHeight()*lines,weight);
            size.topMargin=dp(top);
            return size;
        }
    }

    public static final class Chat extends ConversationPage {
        private boolean qrSelection;
        private final ActivityResultLauncher<String> imagePicker=registerForActivityResult(new ActivityResultContracts.GetContent(),this::attach);
        public Chat(){super(R.layout.screen_chat);}
        @Override protected void render(){
            if(!ShareBoxViewModel.demo()){
                Conversation thread=state.chats.get(itemId());
                if(thread==null){missing("Không tìm thấy cuộc trò chuyện");return;}
                header(thread.name);
                Product listing=state.product(thread.productId);
                if(listing!=null){
                    LinearLayout info=panel();
                    add(info,productSummary(listing,listing.price()),0);
                    click(info,R.drawable.sb_card,()->open(R.id.product,listing.id));
                    add(frame.above,info,2);
                }
                renderMessages(thread,false);
                note(frame.footer,getString(R.string.sb_live_operation_unavailable),R.color.sb_warning);
                return;
            }
            Product p=product();
            if(p==null){missing("Không tìm thấy cuộc trò chuyện");return;}
            Conversation c=vm.chat(p);
            header(c.name);frame.header.addView(button("⋯",false,()->options(c,this::refresh)));
            LinearLayout info=panel();
            add(info,productSummary(p,p.price()+"  ·  "+(vm.blocked(p)?"Đã chặn":"Đang hoạt động")),0);
            click(info,R.drawable.sb_card,()->open(R.id.product,p.id));add(frame.above,info,2);
            renderMessages(c,false);
            if(!vm.blocked(p)){
                LinearLayout hint=col();hint.setPadding(dp(12),dp(3),dp(12),dp(5));hint.setBackgroundResource(R.drawable.sb_tint);
                add(hint,meta("Đã thống nhất với chủ đồ?"),5);
                add(hint,button("Tạo yêu cầu",true,()->openRequest(p,DEMO,3)),5);add(frame.footer,hint,0);
                compose(frame.footer,false,s->{if(vm.send(p,Message.text(s,true,ShareBoxViewModel.clock())))renderMessages(c,true);},
                        ()->pick(false),()->pick(true));
            }else note(frame.footer,"Bạn đã chặn người dùng này. Hãy bỏ chặn để tiếp tục.",R.color.sb_error);
        }
        private void renderMessages(Conversation c,boolean scroll){
            if(c.messages.isEmpty())empty(frame.content,"◇","Bắt đầu trò chuyện","Hãy hỏi chủ đồ về lịch trống và tiền đặt cọc.","",null);
            else {
                pageList(c.messages,1,this::bubble);
                if(scroll||memory.getBoolean("scrolled"))scrollLatest(c.messages.size());
            }
            memory.putBoolean("scrolled",true);
        }
        private void pick(boolean qr){qrSelection=qr;imagePicker.launch("image/*");}
        private void attach(Uri uri){
            if(uri==null||frame==null)return;
            Product p=product();if(p==null||vm.blocked(p))return;
            boolean qr=qrSelection;
            Message image=new Message(qr?"Mã QR":"Ảnh máy thực tế",true,ShareBoxViewModel.clock(),uri.toString(),null,qr);
            LinearLayout preview=col();ImageView pic=image(Art.CAMERA,uri.toString(),true);
            preview.addView(pic,new LinearLayout.LayoutParams(-1,dp(220)));
            if(qr)note(preview,QR_NOTE,R.color.sb_warning);
            new AlertDialog.Builder(requireContext()).setTitle(qr?"Gửi mã QR":"Gửi ảnh").setView(preview)
                    .setNegativeButton("Hủy",null).setPositiveButton("Gửi",(d,n)->{
                        if(vm.send(p,image))renderMessages(vm.chat(p),true);
                    }).show();
        }
    }

    public static final class Assistant extends ConversationPage{
        private boolean observed;
        public Assistant(){super(R.layout.screen_ai_chat);}
        @Override protected void render(){
            header("ShareBox AI");
            TextView introduction=meta("Trợ lý tự động · luôn sẵn sàng. Muốn thương lượng, hãy dùng Chat với chủ đồ.");
            introduction.setPadding(dp(16),dp(6),dp(16),dp(6));
            add(frame.above,introduction,4);
            chips(frame.footer,new String[]{"Thuê theo ngày hay theo tuần?","Mượn đồ hoạt động thế nào?","Tiền cọc là gì?","Gợi ý theo ngân sách"},-1,
                    i->vm.ask(new String[]{"Thuê theo ngày hay theo tuần?","Mượn đồ hoạt động thế nào?","Tiền cọc là gì?","Gợi ý theo ngân sách"}[i]));
            compose(frame.footer,true,vm::ask,null,null);
            if(!observed){
                observed=true;vm.changes().observe(getViewLifecycleOwner(),ignored->messages());
            }else messages();
        }
        private void messages(){
            if(frame==null)return;
            List<Object> rows=new ArrayList<>(state.assistant);
            int insert=Math.min(2,rows.size());
            for(int id:new int[]{7,3}){
                Product p=state.product(id);
                if(p!=null&&p.status==Status.ACTIVE)rows.add(insert++,p);
            }
            if(state.assistantBusy)rows.add(Message.text("•••  Đang trả lời",false,""));
            pageList(rows,1,row->{
                if(row instanceof Message)return bubble((Message)row);
                Product p=(Product)row;
                LinearLayout card=panel();add(card,productSummary(p,p.price()+" · Cọc "+money(p.deposit)),0);
                click(card,R.drawable.sb_card,()->open(R.id.product,p.id));return card;
            });
            if(state.assistant.size()>2)scrollLatest(rows.size());
        }
        @Override public void onDestroyView(){observed=false;super.onDestroyView();}
    }
}
