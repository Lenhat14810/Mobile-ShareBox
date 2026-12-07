package com.example.shareboxapp.ui.messaging;

import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.*;
import com.example.shareboxapp.R;
import com.example.shareboxapp.data.supabase.SupabaseDataRepository.Recommendation;
import com.example.shareboxapp.databinding.ComponentComposerBinding;
import com.example.shareboxapp.ui.ShareBoxViewModel;
import java.util.*;
import static com.example.shareboxapp.data.Models.*;

public final class AiChatFragment extends ConversationPage {
    private boolean observed;
    private ComponentComposerBinding composer;
    public AiChatFragment(){super(R.layout.screen_ai_chat);}
    @Override protected void render(){
        header("ShareBox AI");
        TextView introduction=meta(getString(R.string.sb_ai_intro));
        introduction.setPadding(dp(16),dp(6),dp(16),dp(6));
        add(frame.above,introduction,4);
        composer=ComponentComposerBinding.inflate(getLayoutInflater(),frame.footer,false);
        EditText input=composer.messageInput;
        input.setHint(R.string.sb_assistant_message_hint);
        input.setText(memory.getString("assistantDraft",""));
        input.addTextChangedListener(new TextWatcher(){
            @Override public void beforeTextChanged(CharSequence s,int start,int count,int after){}
            @Override public void onTextChanged(CharSequence s,int start,int before,int count){
                memory.putString("assistantDraft",s.toString());
            }
            @Override public void afterTextChanged(Editable value){}
        });
        input.setOnEditorActionListener((view,action,event)->{
            if(action!=EditorInfo.IME_ACTION_SEND)return false;
            submit();
            return true;
        });
        composer.sendMessage.setOnClickListener(view->submit());
        add(frame.footer,composer.getRoot(),2);
        if(!observed){
            observed=true;
            vm.assistantUpdates().observe(getViewLifecycleOwner(),ignored->messages());
        }else messages();
    }

    private void submit(){
        EditText input=composer.messageInput;
        String message=value(input);
        if(message.codePointCount(0,message.length())>ShareBoxViewModel.MAX_ASSISTANT_MESSAGE_LENGTH){
            input.setError(getString(R.string.sb_ai_message_too_long,ShareBoxViewModel.MAX_ASSISTANT_MESSAGE_LENGTH));
            return;
        }
        if(vm.ask(message))input.setText("");
    }

    private void messages(){
        if(frame==null)return;
        state=vm.state;
        composer.sendMessage.setEnabled(!state.assistantBusy);
        List<Object> rows=new ArrayList<>();
        for(Message message:state.assistant){
            rows.add(message);
            rows.addAll(vm.recommendations(message));
        }
        if(rows.isEmpty())rows.add(Message.text(getString(R.string.sb_ai_example),false,""));
        if(state.assistantBusy)rows.add(Message.text(getString(R.string.sb_ai_loading),false,""));
        if(vm.assistantError()!=0)rows.add(vm.assistantError());
        pageList(rows,1,row->{
            if(row instanceof Message)return bubble((Message)row);
            if(row instanceof Recommendation)return recommendationCard((Recommendation)row);
            LinearLayout error=panel();
            add(error,body(getString((Integer)row)),0);
            if(vm.canRetryAssistant())add(error,button(getString(R.string.sb_ai_retry),false,vm::retryAssistant),6);
            return error;
        });
        if(!state.assistant.isEmpty())scrollLatest(rows.size());
    }

    private View recommendationCard(Recommendation item){
        Product product=item.product;
        LinearLayout card=panel();
        String subtitle=product.location.isEmpty()?product.price():product.price()+" · "+product.location;
        add(card,productSummary(product,subtitle),0);
        add(card,meta(item.reason),6);
        click(card,R.drawable.sb_card,()->{
            View origin=getView();
            vm.openRecommendation(item,id->{
                if(origin!=null&&getView()==origin)open(R.id.product,id);
            },()->{
                if(origin!=null&&getView()==origin)shortNote(getString(R.string.sb_ai_listing_unavailable));
            });
        });
        return card;
    }

    @Override public void onDestroyView(){
        observed=false;
        composer=null;
        super.onDestroyView();
    }
}
