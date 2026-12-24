package com.example.shareboxapp.ui.messaging;

import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import androidx.appcompat.app.AlertDialog;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import androidx.core.view.ViewCompat;
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat;
import com.example.shareboxapp.R;
import com.example.shareboxapp.data.supabase.SupabaseDataRepository.ChatInboxAction;
import com.example.shareboxapp.ui.Page;
import java.util.*;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import static com.example.shareboxapp.data.Models.*;

public final class InboxFragment extends Page {
    public InboxFragment(){super(R.layout.screen_chats);}
    @Override public void onResume(){
        super.onResume();
        if(frame==null)return;
        vm.ensureChats();
        var adapter=frame.items.getAdapter();
        if(adapter!=null)adapter.notifyItemRangeChanged(0,adapter.getItemCount());
    }
    @Override protected void reloadPage(Consumer<Boolean> done){vm.reloadChats(done);}
    @Override protected void render(){
        weight(tabHeader(), text(getString(R.string.sb_tab_chat_title), 20, R.color.sb_ink, true));
        frame.above.setPadding(dp(16),dp(10),dp(16),dp(5));
        LinearLayout ai=panel();ai.setBackgroundResource(R.drawable.sb_gradient);
        TextView name=title("✧   ShareBox AI");name.setTextColor(WHITE);add(ai,name,0);
        TextView assistant=meta("Trợ lý tự động – tìm đồ, so sánh giá thuê");assistant.setTextColor(0xffe5edff);add(ai,assistant,5);
        click(ai,R.drawable.sb_gradient,()->open(R.id.ai_chat));add(frame.above,ai,0);
        space(frame.above,12);
        searchBar(frame.above,"Tìm cuộc trò chuyện",memory.getString("query",""),s->{memory.putString("query",s);update();},null);
        boolean showBlocked=memory.getBoolean("show_blocked");
        if(showBlocked||state.chats.values().stream().anyMatch(c->c.blockedByMe)){
            int label=showBlocked?R.string.sb_chat_all_threads:R.string.sb_chat_blocked_threads;
            add(frame.above,textAction(getString(label),()->{
                memory.putBoolean("show_blocked",!showBlocked);
                refresh();
            }),6);
        }
        add(frame.above,title(getString(showBlocked?R.string.sb_chat_blocked_threads:R.string.sb_inbox_chat_title)),6);
        update();
    }
    private void update(){
        String q=search(memory.getString("query",""));
        boolean showBlocked=memory.getBoolean("show_blocked");
        List<Conversation> data=state.chats.values().stream()
                .filter(c->c.preview!=null||vm.chatTransaction(c.id)!=null)
                .filter(c->showBlocked?c.blockedByMe:!c.hiddenInInbox).filter(c->{
            Product p=state.product(c.productId);
            return search(c.name+" "+(p==null?"":p.name)).contains(q);
        }).collect(Collectors.toList());
        pageLoading(vm.updatingInbox());
        frame.content.removeAllViews();
        if(vm.chatsFailed()){
            add(frame.content,button(getString(R.string.sb_live_retry),false,vm::reloadChats),6);
        }else if(data.isEmpty()&&vm.loadingChats()){
            pageLoading(true);
        }
        if(data.isEmpty()){
            frame.items.setVisibility(View.GONE);frame.scroll.setVisibility(View.VISIBLE);
            if(!vm.chatsFailed()&&!vm.loadingChats()&&showBlocked){
                add(frame.content,meta(getString(R.string.sb_chat_no_blocked_threads)),6);
            }else if(!vm.chatsFailed()&&!vm.loadingChats()){
                empty(frame.content,"◇","Chưa có cuộc trò chuyện",
                        "Chat với chủ đồ từ trang chi tiết sản phẩm để bắt đầu.",
                        "Khám phá",()->host.openTab(R.id.explore));
            }
        }else pageList(data,1,this::conversationCard);
    }
    private View conversationCard(Conversation c){
        Message latest=c.preview!=null?c.preview:c.latest();
        LinearLayout panel=panel(), row=row();
        panel.setPaddingRelative(dp(10),dp(9),dp(10),dp(9));
        View participant = portrait(c.initials, c.avatarUrl, 48);
        participant.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        row.addView(participant);
        LinearLayout words=col();
        words.setPaddingRelative(dp(8),0,0,0);
        LinearLayout actions=row();
        boolean unread=c.unread>0;
        row.setGravity(Gravity.CENTER_VERTICAL);
        actions.setGravity(Gravity.CENTER_VERTICAL);
        TextView name=text(c.name,15,R.color.sb_ink,unread);
        TextView preview=text((latest.mine?"Bạn: ":"")+latest.text,12,R.color.sb_muted,unread);
        LinearLayout.LayoutParams previewSize=inboxTextSize(preview,-1,0,1,3);
        actions.addView(name,inboxTextSize(name,0,1,1,0));
        TextView timestamp=meta(latest.time);
        timestamp.setSingleLine(true);
        LinearLayout.LayoutParams timeSize=new LinearLayout.LayoutParams(-2,-2);
        timeSize.setMarginEnd(dp(3));
        actions.addView(timestamp,timeSize);

        if(unread){
            TextView badge=text("",10,R.color.sb_paper,true);
            badge.setTextColor(WHITE);
            badge.setGravity(Gravity.CENTER);
            badge.setMaxLines(1);
            badge.setAutoSizeTextTypeUniformWithConfiguration(8,10,1,android.util.TypedValue.COMPLEX_UNIT_SP);
            badge.setBackgroundResource(R.drawable.sb_unread_badge);
            badge.setContentDescription(getString(R.string.sb_notification_unread));
            int badgeSide=getResources().getDimensionPixelSize(R.dimen.sb_inbox_badge);
            LinearLayout.LayoutParams badgeSize=new LinearLayout.LayoutParams(badgeSide,badgeSide);
            badgeSize.setMarginStart(dp(4));
            actions.addView(badge,badgeSize);
        }

        add(words,actions,0);
        words.addView(preview,previewSize);
        if(c.blocked()){
            TextView blocked=meta(getString(c.blockedByMe?R.string.sb_chat_blocked_label:R.string.sb_peer_blocked_label));
            if(c.blockedByMe)blocked.setContentDescription(getString(R.string.sb_chat_blocked));
            add(words,blocked,0);
        }
        weight(row,words);
        add(panel,row,0);
        click(panel,unread?R.drawable.sb_tint:R.drawable.sb_card,()->open(R.id.chat,c.id));
        panel.setOnLongClickListener(v->{showActions(c);return true;});
        ViewCompat.replaceAccessibilityAction(panel,AccessibilityNodeInfoCompat.AccessibilityActionCompat.ACTION_LONG_CLICK,
                getString(R.string.sb_chat_actions),(v,args)->{showActions(c);return true;});
        return panel;
    }

    private BottomSheetDialog actions;

    private void showActions(Conversation conversation){
        if(actions!=null)return;
        BottomSheetDialog sheet=new BottomSheetDialog(requireContext());
        actions=sheet;
        LinearLayout body=col();
        body.setPadding(dp(16),dp(10),dp(16),dp(20));
        var surface=shape(color(R.color.sb_paper),0);
        float r=dp(24);
        surface.setCornerRadii(new float[]{r,r,r,r,0,0,0,0});
        body.setBackground(surface);
        View handle=new View(requireContext());
        handle.setBackground(shape(color(R.color.sb_muted),4));
        handle.setAlpha(.45f);
        LinearLayout.LayoutParams grip=new LinearLayout.LayoutParams(dp(42),dp(4));
        grip.gravity=Gravity.CENTER_HORIZONTAL;
        body.addView(handle,grip);
        LinearLayout header=row();
        header.setPadding(dp(10),dp(18),dp(10),dp(12));
        header.addView(portrait(conversation.initials,conversation.avatarUrl,46));
        TextView name=title(conversation.name);
        name.setPaddingRelative(dp(12),0,0,0);
        ViewCompat.setAccessibilityHeading(name,true);
        weight(header,name);
        add(body,header,0);
        option(body,sheet,R.drawable.sb_ic_mark_read,R.string.sb_chat_mark_read,R.color.sb_accent,
                ()->vm.updateChatInbox(conversation.id,ChatInboxAction.READ,R.string.sb_chat_mark_read_done));
        option(body,sheet,R.drawable.sb_ic_trash,R.string.sb_chat_delete,R.color.sb_error,
                ()->confirmAction(conversation,R.string.sb_chat_delete,R.string.sb_chat_delete_confirm,
                        ChatInboxAction.DELETE,R.string.sb_chat_delete_done));
        boolean unblock=conversation.blockedByMe;
        int label=unblock?R.string.sb_chat_unblock:R.string.sb_chat_block;
        option(body,sheet,R.drawable.sb_ic_block,label,R.color.sb_ink,
                ()->confirmAction(conversation,label,unblock?R.string.sb_peer_unblock_confirm:R.string.sb_chat_block_confirm,
                        unblock?ChatInboxAction.UNBLOCK:ChatInboxAction.BLOCK,
                        unblock?R.string.sb_chat_unblock_done:R.string.sb_chat_block_done));
        sheet.setContentView(body);
        View container=sheet.findViewById(com.google.android.material.R.id.design_bottom_sheet);
        if(container!=null)container.post(()->{
            if(actions==sheet)container.setBackgroundColor(android.graphics.Color.TRANSPARENT);
        });
        sheet.setCanceledOnTouchOutside(true);
        sheet.setOnDismissListener(d->{if(actions==sheet)actions=null;});
        sheet.show();
    }

    private void option(LinearLayout body,BottomSheetDialog sheet,int icon,int label,int tint,Runnable run){
        TextView action=text(getString(label),16,tint==R.color.sb_error?tint:R.color.sb_ink,false);
        action.setMinHeight(dp(56));
        action.setGravity(Gravity.CENTER_VERTICAL);
        action.setPaddingRelative(dp(14),dp(8),dp(14),dp(8));
        action.setCompoundDrawablesRelativeWithIntrinsicBounds(icon,0,0,0);
        androidx.core.widget.TextViewCompat.setCompoundDrawableTintList(action,android.content.res.ColorStateList.valueOf(color(tint)));
        action.setCompoundDrawablePadding(dp(16));
        click(action,0,dp(14),()->{sheet.dismiss();run.run();});
        add(body,action,2);
    }

    @Override public void onDestroyView(){
        if(actions!=null)actions.dismiss();
        actions=null;
        super.onDestroyView();
    }

    private void confirmAction(Conversation conversation,int label,int message,ChatInboxAction action,int success){
        String description=getString(message,conversation.name);
        if(action==ChatInboxAction.BLOCK)description=getString(R.string.sb_peer_block_inbox,description);
        new AlertDialog.Builder(requireContext()).setTitle(label).setMessage(description)
                .setNegativeButton(android.R.string.cancel,null)
                .setPositiveButton(label,(dialog,which)->vm.updateChatInbox(conversation.id,action,success)).show();
    }

    private LinearLayout.LayoutParams inboxTextSize(TextView text,int width,float weight,int lines,int top){
        text.setMaxLines(lines);
        text.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams size=new LinearLayout.LayoutParams(width,text.getLineHeight()*lines,weight);
        size.topMargin=dp(top);
        return size;
    }
}
