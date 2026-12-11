package com.example.shareboxapp.ui.messaging;

import android.app.DatePickerDialog;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.LruCache;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AlertDialog;
import androidx.recyclerview.widget.LinearLayoutManager;

import com.example.shareboxapp.R;
import com.example.shareboxapp.data.supabase.SupabaseDataRepository;
import com.example.shareboxapp.data.supabase.SupabaseDataRepository.ChatHistory;
import com.example.shareboxapp.data.supabase.SupabaseDataRepository.ChatImageSource;
import com.example.shareboxapp.data.supabase.SupabaseDataRepository.ChatMessage;
import com.example.shareboxapp.databinding.ComponentComposerBinding;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.Locale;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.text.NumberFormat;
import java.util.function.Consumer;

import static com.example.shareboxapp.data.Models.*;

public final class BoxChatFragment extends ConversationPage {
    private ComponentComposerBinding liveComposer;
    private TextView historyStatus, historyRetry, older, sending, transaction;
    private LinearLayout preview;
    private ChatHistory renderedHistory;
    private String renderedAttachment;
    private String importingDraft;
    private boolean followNewMessage;
    private final LruCache<String,Bitmap> images=new LruCache<>(5*1024*1024){
        @Override protected int sizeOf(String key,Bitmap image){return image.getAllocationByteCount();}
    };
    private final ActivityResultLauncher<String[]> picker=registerForActivityResult(
            new ActivityResultContracts.OpenMultipleDocuments(),uris->{
                if(uris.isEmpty())return;
                LinkedHashSet<Uri> selected=new LinkedHashSet<>(uris);
                if(selected.size()>3){
                    if(frame!=null)shortNote(getString(R.string.sb_chat_max_images));
                    return;
                }
                ArrayList<String> files=new ArrayList<>();
                for(Uri uri:selected)files.add(uri.toString());
                Context context=requireContext().getApplicationContext();
                String draft=UUID.randomUUID().toString();
                memory.putString("importDraft",draft);
                memory.putStringArrayList("importUris",files);
                memory.putStringArrayList("importGrants",BoxChatDraftImage.retainReadGrants(context,draft,files));
                prepareAttachment();
            });

    public BoxChatFragment(){super(R.layout.screen_chat);}

    @Override public void onStart(){
        super.onStart();
        BoxChatDraftImage.prune(requireContext().getApplicationContext(),memory.getString("attachmentCacheId"),
                memory.getString("importDraft"));
        vm.openLiveChat(itemId());
        prepareAttachment();
        refresh();
    }

    @Override public void onStop(){
        vm.closeLiveChat(itemId());
        super.onStop();
    }

    @Override protected void reloadPage(Consumer<Boolean> done){
        vm.refreshLiveChat(itemId(),done);
    }

    @Override protected void render(){
        Conversation thread=state.chats.get(itemId());
        if(thread==null){missing("Không tìm thấy cuộc trò chuyện");return;}
        header(thread.name);
        Product listing=state.product(thread.productId);
        if(listing!=null){
            LinearLayout info=panel();
            add(info,productSummary(listing,listing.owner),0);
            click(info,R.drawable.sb_card,()->open(R.id.product,listing.id));
            add(frame.above,info,2);
        }
        transaction=button(getString(R.string.sb_chat_linked_transaction),false,this::openRentAction);
        add(frame.above,transaction,4);
        historyStatus=meta("");
        historyStatus.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        add(frame.above,historyStatus,4);
        historyRetry=button(getString(R.string.sb_chat_retry),false,vm::retryLiveChat);
        add(frame.above,historyRetry,4);
        older=button(getString(R.string.sb_chat_older),false,()->{
            vm.loadOlderMessages();
            older.setEnabled(!vm.loadingChatHistory(itemId()));
        });
        add(frame.above,older,4);
        renderLiveComposer();
        refreshLive();
    }

    private void openRentAction(){
        Integer linked=vm.chatTransaction(itemId());
        if(linked!=null){open(R.id.tx_detail,linked);return;}
        View origin=getView();
        vm.loadRentOffer(itemId(),offer->{
            if(origin==null||getView()!=origin||!isResumed())return;
            if(offer==null){
                if(vm.chatOwner(itemId()))chooseRentDates(origin);
                else shortNote(getString(R.string.sb_chat_rent_no_offer));
                return;
            }
            NumberFormat amount=NumberFormat.getNumberInstance(Locale.forLanguageTag("vi-VN"));
            DateTimeFormatter dates=DateTimeFormatter.ofPattern("dd/MM/uuuu");
            String summary=getString(R.string.sb_chat_rent_summary,dates.format(offer.start),dates.format(offer.end),
                    amount.format(offer.daily),amount.format(offer.fee),amount.format(offer.deposit));
            AlertDialog.Builder dialog=new AlertDialog.Builder(requireContext())
                    .setTitle(R.string.sb_chat_rent_offer).setMessage(summary)
                    .setNegativeButton(android.R.string.cancel,null);
            if(vm.chatOwner(itemId())){
                dialog.setPositiveButton(R.string.sb_chat_rent_replace,(d,w)->chooseRentDates(origin));
            }else{
                dialog.setPositiveButton(R.string.sb_chat_rent_confirm,(d,w)->
                        submitRentRequest(origin,offer.id));
            }
            dialog.show();
        });
    }

    private void submitRentRequest(View origin,String offerId){
        new AlertDialog.Builder(requireContext())
                .setTitle(R.string.sb_chat_rent_submit)
                .setMessage(R.string.sb_chat_rent_submit_summary)
                .setNegativeButton(android.R.string.cancel,null)
                .setPositiveButton(R.string.sb_chat_rent_submit,(d,w)->vm.createRent(itemId(),offerId,linkedId->{
                    if(getView()==origin&&isResumed())open(R.id.tx_detail,linkedId);
                })).show();
    }

    private void chooseRentDates(View origin){
        LocalDate today=LocalDate.now(ZoneId.of("Asia/Ho_Chi_Minh"));
        pickRentDate(R.string.sb_chat_rent_pick_start,today,start->{
            LocalDate firstReturn=start.plusDays(1);
            pickRentDate(R.string.sb_chat_rent_pick_end,firstReturn,end->{
                if(start.isBefore(today)||end.isBefore(firstReturn)||end.isAfter(start.plusDays(13))){
                    shortNote(getString(R.string.sb_chat_rent_dates));
                    return;
                }
                if(getView()!=origin||!isResumed())return;
                new AlertDialog.Builder(requireContext()).setTitle(R.string.sb_chat_rent_send_offer)
                        .setMessage(R.string.sb_chat_rent_offer_consent)
                        .setNegativeButton(android.R.string.cancel,null)
                        .setPositiveButton(R.string.sb_chat_rent_send_offer,(d,w)->vm.offerRent(itemId(),start,end,offer->{
                            if(getView()==origin&&isResumed())shortNote(getString(R.string.sb_chat_rent_offer_sent));
                        })).show();
            });
        });
    }

    private void pickRentDate(int title,LocalDate initial,Consumer<LocalDate> selected){
        DatePickerDialog dialog=new DatePickerDialog(requireContext(),
                (view,year,month,day)->selected.accept(LocalDate.of(year,month+1,day)),
                initial.getYear(),initial.getMonthValue()-1,initial.getDayOfMonth());
        dialog.setTitle(title);
        dialog.show();
    }

    @Override protected void refresh(){
        if(frame==null)return;
        state=vm.state;
        if(liveComposer==null||state.chats.get(itemId())==null){
            liveComposer=null;
            renderedHistory=null;
            renderedAttachment=null;
            images.evictAll();
            super.refresh();
            return;
        }
        refreshLive();
    }

    private void renderLiveComposer(){
        preview=col();
        add(frame.footer,preview,3);
        sending=meta(getString(R.string.sb_chat_sending));
        sending.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        add(frame.footer,sending,3);
        liveComposer=ComponentComposerBinding.inflate(getLayoutInflater(),frame.footer,false);
        EditText input=liveComposer.messageInput;
        input.setText(memory.getString("draft",""));
        input.addTextChangedListener(new TextWatcher(){
            @Override public void beforeTextChanged(CharSequence s,int start,int count,int after){}
            @Override public void onTextChanged(CharSequence s,int start,int before,int count){memory.putString("draft",s.toString());}
            @Override public void afterTextChanged(Editable value){}
        });
        input.setOnEditorActionListener((view,action,event)->{
            if(action!=EditorInfo.IME_ACTION_SEND)return false;
            submit();
            return true;
        });
        liveComposer.sendMessage.setOnClickListener(view->submit());
        liveComposer.attachImage.setVisibility(View.VISIBLE);
        liveComposer.attachImage.setOnClickListener(view->{
            boolean owner=vm.chatOwner(itemId());
            String[] labels=owner?new String[]{
                    getString(R.string.sb_chat_attach),getString(R.string.sb_chat_attach_receipt),
                    getString(R.string.sb_chat_attach_qr)
            }:new String[]{getString(R.string.sb_chat_attach),getString(R.string.sb_chat_attach_receipt)};
            String[] types={"IMAGE","RECEIPT","QR"};
            choose(getString(R.string.sb_chat_attachments),labels,index->chooseImage(types[index]));
        });
        add(frame.footer,liveComposer.getRoot(),2);
    }

    private void chooseImage(String type){
        memory.putString("pickType",type);
        picker.launch(new String[]{"image/jpeg","image/png","image/webp"});
    }

    private void prepareAttachment(){
        String draft=memory.getString("importDraft");
        ArrayList<String> sources=memory.getStringArrayList("importUris");
        if(draft==null||sources==null||draft.equals(importingDraft))return;
        Context context=requireContext().getApplicationContext();
        List<String> grants=memory.getStringArrayList("importGrants");
        importingDraft=draft;
        BoxChatDraftImage.prepare(context,draft,sources,grants==null?Collections.emptyList():grants,ready->{
            if(!draft.equals(memory.getString("importDraft")))return;
            importingDraft=null;
            memory.remove("importDraft");
            memory.remove("importUris");
            memory.remove("importGrants");
            if(ready){
                clearAttachment();
                ArrayList<String> previews=new ArrayList<>();
                for(int i=0;i<sources.size();i++){
                    previews.add(BoxChatDraftImage.preview(context,draft,i).toString());
                }
                memory.putStringArrayList("attachmentUris",previews);
                memory.putBoolean("attachmentLocal",true);
                memory.putString("attachmentId",draft);
                memory.putString("attachmentCacheId",draft);
                memory.putString("attachmentType",memory.getString("pickType","IMAGE"));
            }else{
                memory.putBoolean("attachmentImportFailed",true);
            }
            refresh();
        });
        memory.remove("attachmentImportFailed");
        refresh();
    }

    private void submit(){
        if(vm.sendingChat(itemId())||memory.containsKey("importDraft"))return;
        EditText input=liveComposer.messageInput;
        String text=value(input);
        if(text.codePointCount(0,text.length())>SupabaseDataRepository.MAX_MESSAGE_LENGTH){
            input.setError(getString(R.string.sb_chat_text_too_long,SupabaseDataRepository.MAX_MESSAGE_LENGTH));
            return;
        }
        List<String> selected=memory.getStringArrayList("attachmentUris");
        if(selected!=null&&!selected.isEmpty()){
            List<ChatImageSource> sources=new ArrayList<>();
            String cacheId=memory.getString("attachmentCacheId",memory.getString("attachmentId"));
            memory.putString("attachmentCacheId",cacheId);
            BoxChatDraftImage.keep(requireContext(),cacheId);
            for(int position=0;position<selected.size();position++){
                Uri original=memory.getBoolean("attachmentLocal")?null:Uri.parse(selected.get(position));
                sources.add(new BoxChatDraftImage(requireContext(),cacheId,position,original));
            }
            String caption=memory.getString("attachmentCaption",text);
            if(vm.sendChatImages(itemId(),memory.getString("attachmentId"),memory.getString("attachmentType"),
                    caption,sources)){
                memory.putString("attachmentCaption",caption);
                refreshLive();
            }
            return;
        }
        if(text.isEmpty())return;
        String attempt=memory.getString("sendId");
        if(attempt==null||!text.equals(memory.getString("sendText"))){
            attempt=UUID.randomUUID().toString();
            memory.putString("sendId",attempt);
            memory.putString("sendText",text);
        }
        if(vm.sendLiveChat(itemId(),attempt,text))refreshLive();
    }

    private static BitmapFactory.Options imageBounds(byte[] bytes){
        BitmapFactory.Options options=new BitmapFactory.Options();
        options.inJustDecodeBounds=true;
        BitmapFactory.decodeByteArray(bytes,0,bytes.length,options);
        return options;
    }

    private static Bitmap decodeImage(byte[] bytes,boolean managed){
        try{
            BitmapFactory.Options options=imageBounds(bytes);
            if(options.outWidth<=0||options.outHeight<=0)return null;
            int longest=Math.max(options.outWidth,options.outHeight);
            if(managed&&(longest>8192||(long)options.outWidth*options.outHeight>24_000_000))return null;
            options.inJustDecodeBounds=false;
            options.inSampleSize=1;
            while(longest/options.inSampleSize>1024)options.inSampleSize*=2;
            return BitmapFactory.decodeByteArray(bytes,0,bytes.length,options);
        }catch(IllegalArgumentException|OutOfMemoryError failedDecode){
            return null;
        }
    }

    private void clearAttachment(){
        if(getContext()!=null)BoxChatDraftImage.discard(requireContext().getApplicationContext(),
                memory.getString("attachmentCacheId"));
        memory.remove("attachmentCacheId");
        memory.remove("attachmentUri");
        memory.remove("attachmentUris");
        memory.remove("attachmentId");
        memory.remove("attachmentType");
        memory.remove("attachmentCaption");
        memory.remove("attachmentLocal");
    }

    private void renderPreview(boolean busy){
        String pending=memory.getString("attachmentId");
        boolean changed=!Objects.equals(renderedAttachment,pending);
        if(changed){
            renderedAttachment=pending;
            preview.removeAllViews();
            if(pending!=null){
                LinearLayout strip=row();
                List<String> files=memory.getStringArrayList("attachmentUris");
                if(files==null)files=java.util.Collections.emptyList();
                for(String uri:files){
                    ImageView thumbnail=image(Art.CAMERA,uri,false);
                    thumbnail.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
                    strip.addView(thumbnail,new LinearLayout.LayoutParams(dp(48),dp(48)));
                }
                String type=memory.getString("attachmentType");
                String description=getString(R.string.sb_chat_attachment_count,files.size());
                if("QR".equals(type)){
                    description=getString(R.string.sb_chat_qr_ready);
                }else if("RECEIPT".equals(type)){
                    description=getString(R.string.sb_chat_receipt_ready);
                }
                TextView label=meta(description);
                label.setPaddingRelative(dp(8),0,0,0);
                weight(strip,label);
                add(preview,strip,0);
                add(preview,button(getString(R.string.sb_chat_remove_attachment),false,()->{
                    if(memory.containsKey("attachmentCaption")){
                        String draft=memory.getString("attachmentId");
                        vm.reconcileDiscardedDraft(itemId(),draft,()->{
                            if(getView()!=null&&Objects.equals(draft,memory.getString("attachmentId"))){
                                clearAttachment();
                                refreshLive();
                            }
                        });
                    }else{
                        clearAttachment();
                        refreshLive();
                    }
                }),2);
            }
        }
        preview.setVisibility(pending==null?View.GONE:View.VISIBLE);
        if(pending!=null)preview.getChildAt(1).setEnabled(!busy);
    }

    private void refreshLive(){
        String acknowledged=vm.acknowledgedMessage(itemId());
        String attempt=memory.getString("sendId");
        String pending=memory.getString("attachmentId");
        if(pending!=null&&vm.chatUploadExpired(itemId(),pending)){
            // PT410 explicitly means no message was published. A fresh UUID can retry this selection.
            pending=UUID.randomUUID().toString();
            memory.putString("attachmentId",pending);
            memory.remove("attachmentCaption");
        }
        boolean sent=(attempt!=null&&attempt.equals(acknowledged))||(pending!=null&&pending.equals(acknowledged));
        if(sent)followNewMessage=true;
        if(attempt!=null&&attempt.equals(acknowledged)){
            if(value(liveComposer.messageInput).equals(memory.getString("sendText")))liveComposer.messageInput.setText("");
            memory.remove("sendId");
            memory.remove("sendText");
        }
        if(pending!=null&&pending.equals(acknowledged)){
            if(value(liveComposer.messageInput).equals(memory.getString("attachmentCaption",""))){
                liveComposer.messageInput.setText("");
            }
            clearAttachment();
        }

        boolean busy=vm.sendingChat(itemId());
        boolean preparing=memory.containsKey("importDraft");
        boolean importFailed=memory.getBoolean("attachmentImportFailed");
        int error=vm.chatHistoryError(itemId());
        boolean allowed=error!=R.string.sb_chat_not_allowed;
        Conversation conversation=state.chats.get(itemId());
        boolean blocked=conversation!=null&&conversation.blockedByMe;
        liveComposer.sendMessage.setEnabled(allowed&&!blocked&&!busy&&!preparing);
        boolean sealed=memory.containsKey("attachmentCaption");
        liveComposer.attachImage.setEnabled(allowed&&!blocked&&!busy&&!sealed&&!preparing);
        liveComposer.messageInput.setEnabled(allowed&&!blocked&&!busy&&!sealed);
        List<String> selected=memory.getStringArrayList("attachmentUris");
        int completed=vm.uploadedChatImages(itemId());
        if(preparing){
            sending.setText(R.string.sb_chat_attachment_preparing);
        }else if(busy&&selected!=null&&completed<selected.size()){
            sending.setText(getString(R.string.sb_chat_upload_progress,completed,selected.size()));
        }else if(!busy&&importFailed){
            sending.setText(R.string.sb_chat_attachment_import_failed);
        }else{
            sending.setText(R.string.sb_chat_sending);
        }
        sending.setVisibility(busy||preparing||importFailed?View.VISIBLE:View.GONE);
        renderPreview(busy||preparing);
        boolean linked=vm.chatTransaction(itemId())!=null;
        transaction.setText(linked?R.string.sb_chat_linked_transaction:
                vm.chatOwner(itemId())?R.string.sb_chat_rent_manage_offer:R.string.sb_chat_rent_view_offer);
        transaction.setEnabled(allowed&&(!blocked||linked)&&!vm.loadingChatRent(itemId()));
        int status=error;
        if(status==0&&vm.realtimeFailed())status=R.string.sb_chat_realtime_failed;
        if(status==0&&vm.chatReadNeedsRetry(itemId()))status=R.string.sb_chat_read_retry;
        historyRetry.setVisibility(status==0?View.GONE:View.VISIBLE);
        if(status==0&&blocked)status=R.string.sb_chat_blocked;
        historyStatus.setVisibility(status==0?View.GONE:View.VISIBLE);
        if(status!=0)historyStatus.setText(status);

        ChatHistory history=vm.chatHistory(itemId());
        older.setVisibility(history!=null&&history.hasOlder?View.VISIBLE:View.GONE);
        older.setEnabled(!vm.loadingChatHistory(itemId()));
        if(history!=null&&history==renderedHistory)return;
        frame.content.removeAllViews();
        if(history==null||history.messages.isEmpty()){
            frame.items.setVisibility(View.GONE);
            frame.items.setAdapter(null);
            frame.scroll.setVisibility(View.VISIBLE);
            if(history!=null)empty(frame.content,"◇","Bắt đầu trò chuyện",
                    "Hãy hỏi chủ đồ về lịch trống và tiền đặt cọc.","",null);
            else if(error==0)add(frame.content,meta(getString(R.string.sb_live_loading)),8);
            renderedHistory=history;
            return;
        }

        ChatHistory previous=renderedHistory;
        boolean prepended=previous!=null&&!previous.messages.isEmpty()
                &&!history.messages.get(0).id.equals(previous.messages.get(0).id);
        boolean follow=followNewMessage||previous==null||previous.messages.isEmpty()||(!prepended&&!frame.items.canScrollVertically(1));
        int first=-1,offset=0;
        if(!follow&&frame.items.getLayoutManager() instanceof LinearLayoutManager){
            LinearLayoutManager manager=(LinearLayoutManager)frame.items.getLayoutManager();
            first=manager.findFirstVisibleItemPosition();
            View anchor=manager.findViewByPosition(first);
            if(anchor!=null){
                offset=manager.getDecoratedTop(anchor)-frame.items.getPaddingTop();
            }
        }
        renderedHistory=history;
        pageList(history.messages,1,this::messageBubble);
        if(follow){
            followNewMessage=false;
            scrollLatest(history.messages.size());
        }
        else if(first>=0&&first<previous.messages.size()){
            String anchor=previous.messages.get(first).id;
            for(int i=0;i<history.messages.size();i++){
                if(anchor.equals(history.messages.get(i).id)){
                    ((LinearLayoutManager)frame.items.getLayoutManager()).scrollToPositionWithOffset(i,offset);
                    break;
                }
            }
        }
    }

    private View messageBubble(ChatMessage message){
        LinearLayout row=col();
        if("SYSTEM".equals(message.type)){
            TextView notice=meta(getString(R.string.sb_chat_system_notice,message.bubble.text,message.bubble.time));
            notice.setGravity(android.view.Gravity.CENTER);
            add(row,notice,4);
            return row;
        }
        row.setGravity(message.bubble.mine?android.view.Gravity.END:android.view.Gravity.START);
        Conversation thread=state.chats.get(itemId());
        if(thread!=null)add(row,meta(message.bubble.mine?getString(R.string.sb_chat_you):thread.name),0);
        if(message.imagePositions.isEmpty()&&!message.hasLegacyImage()){
            add(row,bubble(message.bubble),2);
            return row;
        }
        List<Integer> positions=message.hasLegacyImage()?java.util.Collections.singletonList(0):message.imagePositions;
        for(int position:positions)add(row,attachmentView(message,position),4);
        add(row,bubble(message.bubble),0);
        return row;
    }

    private View attachmentView(ChatMessage message,int position){
        LinearLayout imagePanel=col();
        ImageView picture=new ImageView(requireContext());
        picture.setAdjustViewBounds(true);
        picture.setScaleType(ImageView.ScaleType.FIT_CENTER);
        int description=R.string.sb_chat_image;
        if("QR".equals(message.type)){
            description=R.string.sb_chat_qr_image;
        }else if("RECEIPT".equals(message.type)){
            description=R.string.sb_chat_receipt_image;
        }
        picture.setContentDescription(getString(description,position+1));
        picture.setMaxHeight(dp(220));
        imagePanel.addView(picture,new LinearLayout.LayoutParams(dp(176),-2));
        TextView unavailable=meta(getString(R.string.sb_chat_image_unavailable));
        unavailable.setTag("image_unavailable");
        unavailable.setVisibility(View.GONE);
        add(imagePanel,unavailable,2);
        TextView retry=button(getString(R.string.sb_chat_retry),false,()->loadAttachment(message,position,picture,imagePanel));
        retry.setTag("image_retry");
        retry.setVisibility(View.GONE);
        add(imagePanel,retry,2);
        picture.post(()->{if(picture.isAttachedToWindow())loadAttachment(message,position,picture,imagePanel);});
        return imagePanel;
    }

    private void loadAttachment(ChatMessage message,int position,ImageView picture,LinearLayout row){
        View retry=row.findViewWithTag("image_retry");
        View unavailable=row.findViewWithTag("image_unavailable");
        retry.setVisibility(View.GONE);
        unavailable.setVisibility(View.GONE);
        String key=message.id+":"+position;
        Bitmap cached=images.get(key);
        if(cached!=null){showAttachment(message,picture,cached);return;}
        vm.loadChatImage(itemId(),message,position,bytes->decodeImage(bytes,!message.hasLegacyImage()),(bitmap,error)->{
            if(!picture.isAttachedToWindow())return;
            if(bitmap!=null){
                images.put(key,bitmap);
                showAttachment(message,picture,bitmap);
            }else if(error==0){
                picture.setVisibility(View.GONE);
                unavailable.setVisibility(View.VISIBLE);
            }else{
                retry.setContentDescription(getString(error));
                retry.setVisibility(View.VISIBLE);
            }
        });
    }

    private void showAttachment(ChatMessage message,ImageView picture,Bitmap bitmap){
        picture.setImageBitmap(bitmap);
        picture.setOnClickListener(view->{
            ImageView full=new ImageView(requireContext());
            full.setAdjustViewBounds(true);
            full.setImageBitmap(bitmap);
            full.setContentDescription(picture.getContentDescription());
            new AlertDialog.Builder(requireContext()).setTitle(picture.getContentDescription()).setView(full)
                    .setPositiveButton(android.R.string.ok,null).show();
        });
    }

    @Override public void onDestroyView(){
        liveComposer=null;
        renderedHistory=null;
        renderedAttachment=null;
        followNewMessage=false;
        images.evictAll();
        super.onDestroyView();
    }
}
