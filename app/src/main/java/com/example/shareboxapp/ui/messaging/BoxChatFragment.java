package com.example.shareboxapp.ui.messaging;

import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.*;
import com.example.shareboxapp.R;
import com.example.shareboxapp.data.supabase.SupabaseDataRepository;
import com.example.shareboxapp.databinding.ComponentComposerBinding;
import java.util.*;
import static com.example.shareboxapp.data.Models.*;

public final class BoxChatFragment extends ConversationPage {
    private ComponentComposerBinding liveComposer;
    private TextView historyRetry;
    private String renderedMessageId;
    private int renderedMessageCount=-1;
    public BoxChatFragment(){super(R.layout.screen_chat);}
    @Override protected void render(){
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
        historyRetry=button(getString(R.string.sb_live_retry),false,vm::loadMessages);
        add(frame.above,historyRetry,4);
        renderLiveComposer();
        refreshLive(thread);
    }
    @Override protected void refresh(){
        if(liveComposer==null){super.refresh();return;}
        if(frame==null)return;
        state=vm.state;
        Conversation thread=state.chats.get(itemId());
        if(thread!=null)refreshLive(thread);
        else{
            liveComposer=null;
            super.refresh();
        }
    }

    private void renderLiveComposer(){
        liveComposer=ComponentComposerBinding.inflate(getLayoutInflater(),frame.footer,false);
        EditText input=liveComposer.messageInput;
        input.setText(memory.getString("draft",""));
        input.addTextChangedListener(new TextWatcher(){
            @Override public void beforeTextChanged(CharSequence s,int start,int count,int after){}
            @Override public void onTextChanged(CharSequence s,int start,int before,int count){
                memory.putString("draft",s.toString());
            }
            @Override public void afterTextChanged(Editable value){}
        });
        input.setOnEditorActionListener((view,action,event)->{
            if(action!=EditorInfo.IME_ACTION_SEND)return false;
            submitLiveMessage();
            return true;
        });
        liveComposer.sendMessage.setOnClickListener(view->submitLiveMessage());
        add(frame.footer,liveComposer.getRoot(),2);
    }

    private void submitLiveMessage(){
        if(vm.sendingChat(itemId()))return;
        EditText input=liveComposer.messageInput;
        String text=value(input);
        if(text.isEmpty())return;
        if(text.codePointCount(0,text.length())>SupabaseDataRepository.MAX_MESSAGE_LENGTH){
            input.setError(getString(R.string.sb_chat_text_too_long,SupabaseDataRepository.MAX_MESSAGE_LENGTH));
            return;
        }
        String attempt=memory.getString("sendId");
        if(attempt==null||!text.equals(memory.getString("sendText"))){
            attempt=UUID.randomUUID().toString();
            memory.putString("sendId",attempt);
            memory.putString("sendText",text);
        }
        if(vm.sendLiveChat(itemId(),attempt,text))liveComposer.sendMessage.setEnabled(false);
    }

    private void refreshLive(Conversation thread){
        String attempt=memory.getString("sendId");
        boolean sent=attempt!=null&&attempt.equals(vm.acknowledgedMessage(itemId()));
        if(sent){
            if(value(liveComposer.messageInput).equals(memory.getString("sendText")))liveComposer.messageInput.setText("");
            memory.remove("sendId");
            memory.remove("sendText");
        }
        liveComposer.sendMessage.setEnabled(!vm.sendingChat(itemId()));
        historyRetry.setVisibility(vm.chatHistoryFailed(itemId())?View.VISIBLE:View.GONE);
        var history=vm.chatHistory(itemId());
        if(history==null){
            frame.content.removeAllViews();
            if(!vm.chatHistoryFailed(itemId()))add(frame.content,meta(getString(R.string.sb_live_loading)),8);
            return;
        }
        int count=thread.messages.size();
        if(count==renderedMessageCount&&Objects.equals(history.latestId,renderedMessageId))return;
        boolean follow=sent||renderedMessageCount<=0||!frame.items.canScrollVertically(1);
        var previous=frame.items.getLayoutManager();
        var position=previous==null?null:previous.onSaveInstanceState();
        frame.content.removeAllViews();
        if(count==0){
            frame.items.setVisibility(View.GONE);
            frame.scroll.setVisibility(View.VISIBLE);
            empty(frame.content,"◇","Bắt đầu trò chuyện","Hãy hỏi chủ đồ về lịch trống và tiền đặt cọc.","",null);
        }else{
            pageList(thread.messages,1,this::bubble);
            if(follow)scrollLatest(count);
            else if(position!=null)frame.items.getLayoutManager().onRestoreInstanceState(position);
        }
        renderedMessageId=history.latestId;
        renderedMessageCount=count;
    }

    @Override public void onDestroyView(){
        liveComposer=null;
        historyRetry=null;
        renderedMessageId=null;
        renderedMessageCount=-1;
        super.onDestroyView();
    }
}
