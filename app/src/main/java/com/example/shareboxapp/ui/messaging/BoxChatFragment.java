package com.example.shareboxapp.ui.messaging;

import android.view.Gravity;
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
import com.example.shareboxapp.ui.controllers.ChatController.ImageSend;
import com.example.shareboxapp.ui.components.PageImageLoader;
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
import java.util.function.Consumer;

import static com.example.shareboxapp.data.Models.*;

public final class BoxChatFragment extends ConversationPage {
    private ComponentComposerBinding liveComposer;
    private View sendProgress;
    private android.app.Dialog viewer;
    private View peerAction, productHeader;
    private View peerTyping;
    private boolean observing, editing;
    private TextView peerRating, historyStatus, historyRetry, older, sending, transaction;
    private LinearLayout preview, replyBar;
    private int replySet;
    private ChatHistory renderedHistory;
    private int renderedRevision = -1;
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

    @Override public void onResume(){
        super.onResume();
        View origin = getView();
        Runnable ready = () -> {
            if (getView() != origin || !isResumed() || !args().getBoolean("requestRent")
                    || memory.getBoolean("rentOpened")) return;
            memory.putBoolean("rentOpened", true);
            openRentAction();
        };
        // Recheck after returning from cancellation or entering via Product Detail.
        if (vm.chatTransaction(itemId()) != null && !vm.chatOwner(itemId()))
            vm.refreshChatRental(ready);
        else ready.run();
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

        // Thêm avatar nhỏ cạnh tiêu đề trên Header
        View peerAvatar=portrait(thread.initials,thread.avatarUrl,34);
        LinearLayout.LayoutParams avatarLp=new LinearLayout.LayoutParams(dp(34),dp(34));
        avatarLp.setMarginStart(dp(8));
        frame.header.addView(peerAvatar,1,avatarLp);

        // Thẻ ngữ cảnh sản phẩm + nút giao dịch gộp chung
        LinearLayout contextCard=panel();
        contextCard.setPadding(dp(12),dp(10),dp(12),dp(10));
        Product listing=state.product(thread.productId);
        if(listing!=null){
            View summary=productSummary(listing,listing.price()+" · "+listing.owner);
            click(summary,0,dp(10),()->open(R.id.product,listing.id));
            add(contextCard,summary,0);
        }
        LinearLayout peer=row();
        peerRating=meta("");
        weight(peer,peerRating);
        peerAction=icon(R.drawable.sb_ic_info,getString(R.string.sb_chat_block),false,this::confirmBlockChange);
        frame.header.addView(peerAction);
        add(contextCard,peer,4);
        transaction=button(getString(R.string.sb_chat_linked_transaction),true,this::openRentAction);
        transaction.setMinHeight(dp(48));
        transaction.setPadding(dp(12),dp(6),dp(12),dp(6));
        add(contextCard,transaction,listing!=null?8:0);
        add(frame.above,contextCard,4);

        historyStatus=meta("");
        historyStatus.setGravity(android.view.Gravity.CENTER);
        historyStatus.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        add(frame.above,historyStatus,4);

        historyRetry=button(getString(R.string.sb_chat_retry),false,vm::retryLiveChat);
        historyRetry.setMinHeight(dp(38));
        add(frame.above,historyRetry,4);

        older=button(getString(R.string.sb_chat_older),false,()->{
            vm.loadOlderMessages();
            older.setEnabled(!vm.loadingChatHistory(itemId()));
        });
        older.setMinHeight(dp(38));
        add(frame.above,older,4);

        renderLiveComposer();
        productHeader=contextCard;
        if(!observing){
            observing=true;
            host.imeVisible().observe(getViewLifecycleOwner(),visible->{
                if(!visible)editing=false;
                updateHeader();
            });
            vm.typingPeer().observe(getViewLifecycleOwner(),ignored->updateTyping());
        }
        updateHeader();
        refreshLive();
    }

    private void updateHeader(){
        if(productHeader==null||frame==null)return;
        boolean typing=editing||Boolean.TRUE.equals(host.imeVisible().getValue());
        productHeader.setVisibility(typing?View.GONE:View.VISIBLE);
        boolean hasControls=historyStatus.getVisibility()==View.VISIBLE
                ||historyRetry.getVisibility()==View.VISIBLE||older.getVisibility()==View.VISIBLE;
        frame.above.setVisibility(typing&&!hasControls?View.GONE:View.VISIBLE);
        if(typing&&!frame.items.canScrollVertically(-1)&&frame.items.getLayoutManager() instanceof LinearLayoutManager){
            ((LinearLayoutManager)frame.items.getLayoutManager()).scrollToPositionWithOffset(0,0);
        }
    }

    private void updateTyping(){
        if(peerTyping==null)return;
        Conversation thread=state.chats.get(itemId());
        boolean show=thread!=null&&!thread.blocked()&&Integer.valueOf(itemId()).equals(vm.typingPeer().getValue());
        peerTyping.setVisibility(show?View.VISIBLE:View.GONE);
    }

    private void confirmBlockChange(){
        Conversation thread=state.chats.get(itemId());
        if(thread==null)return;
        boolean unblock=thread.blockedByMe;
        int label=unblock?R.string.sb_chat_unblock:R.string.sb_chat_block;
        new AlertDialog.Builder(requireContext()).setTitle(label)
                .setMessage(getString(unblock?R.string.sb_peer_unblock_confirm:R.string.sb_peer_block_confirm,thread.name))
                .setNegativeButton(android.R.string.cancel,null)
                .setPositiveButton(label,(dialog,which)->vm.updateChatInbox(thread.id,
                        unblock?SupabaseDataRepository.ChatInboxAction.UNBLOCK:SupabaseDataRepository.ChatInboxAction.BLOCK,
                        unblock?R.string.sb_chat_unblock_done:R.string.sb_chat_block_done)).show();
    }

    private void openRentAction(){
        Integer linked=vm.chatTransaction(itemId());
        if(linked!=null && !vm.canRequestRent(itemId())){open(R.id.tx_detail,linked);return;}
        View origin=getView();
        if (origin != null && vm.canRequestRent(itemId())) chooseRentDates(origin);
    }

    private boolean checkingDates;

    private void chooseRentDates(View origin){
        Conversation chat = state.chats.get(itemId());
        if (checkingDates || chat == null) return;
        checkingDates = true;
        vm.bookedRanges(chat.productId, ranges -> {
            checkingDates = false;
            if (getView() != origin || !isResumed() || !vm.canRequestRent(itemId())) return;
            if (ranges == null) {
                shortNote(getString(R.string.sb_dates_error));
                return;
            }
            new RentalDateSheet(this, ranges, (start, end) -> {
                if(getView()!=origin || !isResumed() || !vm.canRequestRent(itemId()))return;
                vm.requestRent(itemId(),start,end,linkedId->{
                    if(getView()==origin && isResumed())open(R.id.tx_detail,linkedId);
                });
            }).show();
        });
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
        // Keep the composer separate from the typing bubble on the chat canvas.
        frame.footer.setBackground(null);
        frame.footer.setElevation(0);
        peerTyping=typingBubble();
        peerTyping.setPaddingRelative(dp(14),dp(5),dp(14),dp(4));
        peerTyping.setVisibility(View.GONE);
        frame.footer.addView(peerTyping, LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        LinearLayout composer = col();
        composer.setBackgroundResource(R.color.sb_paper);
        add(frame.footer,composer,0);
        preview=col();
        add(composer,preview,3);
        sending=meta(getString(R.string.sb_chat_attachment_import_failed));
        sending.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        add(composer,sending,3);
        sendProgress=inlineLoading(composer,3);
        liveComposer=ComponentComposerBinding.inflate(getLayoutInflater(),composer,false);
        EditText input=liveComposer.messageInput;
        input.setText(memory.getString("draft",""));
        input.addTextChangedListener(new TextWatcher(){
            @Override public void beforeTextChanged(CharSequence s,int start,int count,int after){}
            @Override public void onTextChanged(CharSequence s,int start,int before,int count){
                memory.putString("draft",s.toString());
                vm.composing(itemId(),input.hasFocus()&&s.toString().trim().length()>0);
            }
            @Override public void afterTextChanged(Editable value){}
        });
        input.setOnFocusChangeListener((v,focused)->{
            editing=focused;
            if(!focused)vm.composing(itemId(),false);
            updateHeader();
        });
        input.setOnClickListener(v->{
            editing=true;
            updateHeader();
        });
        input.setOnEditorActionListener((view,action,event)->{
            if(action!=EditorInfo.IME_ACTION_SEND)return false;
            submit();
            return true;
        });
        liveComposer.sendMessage.setOnClickListener(view->submit());
        liveComposer.attachImage.setVisibility(View.VISIBLE);
        liveComposer.attachImage.setOnClickListener(view->chooseImage());
        replyBar = col();
        replySet = 0;
        add(composer,replyBar,0);
        add(composer,liveComposer.getRoot(),2);
    }

    private void updateReplies(boolean enabled) {
        int next = enabled ? vm.quickReplies(itemId()) : 0;
        replyBar.setVisibility(next == 0 ? View.GONE : View.VISIBLE);
        if (next == replySet) return;
        replySet = next;
        replyBar.removeAllViews();
        if (next == 0) return;
        String[] replies = getResources().getStringArray(next);
        chips(replyBar,replies,-1,index -> {
            if (liveComposer == null || vm.quickReplies(itemId()) != next) return;
            EditText draft = liveComposer.messageInput;
            if (!draft.isEnabled()) return;
            if (draft.length() > 0 && !Character.isWhitespace(draft.getText().charAt(draft.length()-1))) draft.append(" ");
            draft.append(replies[index]);
            draft.setSelection(draft.length());
        });
    }

    private void chooseImage(){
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
                memory.putString("attachmentType","IMAGE");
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
        vm.composing(itemId(),false);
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
                // Ownership of the files transfers to the outbox until history confirms their UUID.
                memory.remove("attachmentCacheId");
                clearAttachment();
                input.setText("");
                followNewMessage=true;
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

    private static Bitmap decodeImage(byte[] bytes,boolean managed,int edge){
        try{
            BitmapFactory.Options options=imageBounds(bytes);
            if(options.outWidth<=0||options.outHeight<=0)return null;
            int longest=Math.max(options.outWidth,options.outHeight);
            if(managed&&(longest>8192||(long)options.outWidth*options.outHeight>24_000_000))return null;
            options.inJustDecodeBounds=false;
            options.inSampleSize=1;
            while(longest/(options.inSampleSize*2)>=edge)options.inSampleSize*=2;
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
                strip.setBackgroundResource(R.drawable.sb_card);
                strip.setPadding(dp(8),dp(6),dp(8),dp(6));
                List<String> files=memory.getStringArrayList("attachmentUris");
                if(files==null)files=java.util.Collections.emptyList();
                for(String uri:files){
                    ImageView thumbnail=image(Art.CAMERA,uri,false);
                    thumbnail.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
                    LinearLayout.LayoutParams thumbLp=new LinearLayout.LayoutParams(dp(44),dp(44));
                    thumbLp.setMarginEnd(dp(6));
                    strip.addView(thumbnail,thumbLp);
                }
                String type=memory.getString("attachmentType");
                String description=getString(R.string.sb_chat_attachment_count,files.size());
                if("QR".equals(type)){
                    description=getString(R.string.sb_chat_qr_ready);
                }else if("RECEIPT".equals(type)){
                    description=getString(R.string.sb_chat_receipt_ready);
                }
                TextView label=meta(description);
                label.setPaddingRelative(dp(4),0,dp(6),0);
                weight(strip,label);

                TextView remove=textAction("✕",()->{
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
                });
                remove.setTag("remove_attachment");
                remove.setMinHeight(dp(36));
                strip.addView(remove);
                add(preview,strip,0);
            }
        }
        preview.setVisibility(pending==null?View.GONE:View.VISIBLE);
        if(pending!=null){
            View removeBtn=preview.findViewWithTag("remove_attachment");
            if(removeBtn!=null)removeBtn.setEnabled(!busy);
        }
    }

    private void refreshLive(){
        String acknowledged=vm.acknowledgedMessage(itemId());
        String attempt=memory.getString("sendId");
        if(attempt!=null&&attempt.equals(acknowledged)){
            followNewMessage=true;
            if(value(liveComposer.messageInput).equals(memory.getString("sendText")))liveComposer.messageInput.setText("");
            memory.remove("sendId");
            memory.remove("sendText");
        }
        boolean busy=vm.sendingChat(itemId());
        boolean preparing=memory.containsKey("importDraft");
        boolean importFailed=memory.getBoolean("attachmentImportFailed");
        int error=vm.chatHistoryError(itemId());
        boolean allowed=error!=R.string.sb_chat_not_allowed;
        Conversation conversation=state.chats.get(itemId());
        boolean blocked=conversation!=null&&conversation.blocked();
        allowed=allowed&&conversation!=null&&!vm.chatsFailed();
        peerAction.setContentDescription(getString(conversation!=null&&conversation.blockedByMe?R.string.sb_chat_unblock:R.string.sb_chat_block));
        UserRating rating=conversation==null?null:conversation.reputation;
        peerRating.setText(rating==null?getString(R.string.sb_product_rating_unavailable):
                getString(R.string.sb_peer_rating,rating.average,rating.count));
        liveComposer.sendMessage.setEnabled(allowed&&!blocked&&!busy&&!preparing);
        boolean sealed=memory.containsKey("attachmentCaption");
        liveComposer.attachImage.setEnabled(allowed&&!blocked&&!busy&&!sealed&&!preparing);
        liveComposer.messageInput.setEnabled(allowed&&!blocked&&!busy&&!sealed);
        updateReplies(allowed && !blocked && !busy && !sealed && !preparing);
        sendProgress.setVisibility(busy||preparing?View.VISIBLE:View.GONE);
        sending.setVisibility(!busy&&!preparing&&importFailed?View.VISIBLE:View.GONE);
        renderPreview(busy||preparing);
        boolean canRequest = vm.canRequestRent(itemId());
        boolean linked = !canRequest && vm.chatTransaction(itemId()) != null;
        transaction.setVisibility(linked || canRequest ? View.VISIBLE : View.GONE);
        transaction.setText(linked ? R.string.sb_chat_linked_transaction : R.string.sb_chat_rent_submit);
        transaction.setEnabled(allowed&&(!blocked||linked)&&!vm.loadingChatRent(itemId()));
        int status=error;
        if (status==0 && vm.chatHistory(itemId())==null && !vm.loadingChatHistory(itemId())
                && !vm.loadingChats()) status=R.string.sb_chat_history_failed;
        if(status==0&&vm.realtimeFailed())status=R.string.sb_chat_realtime_failed;
        if(status==0&&vm.chatReadNeedsRetry(itemId()))status=R.string.sb_chat_read_retry;
        historyRetry.setVisibility(status==0?View.GONE:View.VISIBLE);
        if(blocked)status=conversation.blockedByMe?R.string.sb_peer_blocked_me:R.string.sb_peer_blocked_other;
        historyStatus.setVisibility(status==0?View.GONE:View.VISIBLE);
        if(status!=0)historyStatus.setText(status);

        ChatHistory history=vm.chatHistory(itemId());
        pageLoading(history==null && status==0 && (vm.loadingChatHistory(itemId()) || vm.loadingChats()));
        older.setVisibility(history!=null&&history.hasOlder?View.VISIBLE:View.GONE);
        older.setEnabled(!vm.loadingChatHistory(itemId()));
        if(blocked)vm.composing(itemId(),false);
        updateTyping();
        updateHeader();
        if(history!=null&&history==renderedHistory&&renderedRevision==vm.imageRevision())return;
        renderedRevision=vm.imageRevision();
        List<ImageSend> pendingImages=vm.pendingImages(itemId());
        List<ChatMessage> messages=history==null?Collections.emptyList():history.messages;
        frame.content.removeAllViews();
        if(messages.isEmpty()&&pendingImages.isEmpty()){
            frame.items.setVisibility(View.GONE);
            frame.items.setAdapter(null);
            frame.scroll.setVisibility(View.VISIBLE);
            if(history!=null)empty(frame.content,"◇","Bắt đầu trò chuyện",
                    "Hãy hỏi chủ đồ về lịch trống và tiền đặt cọc.","",null);
            renderedHistory=history;
            return;
        }

        ChatHistory previous=renderedHistory;
        boolean prepended=previous!=null&&!previous.messages.isEmpty()
                &&!messages.isEmpty()&&!messages.get(0).id.equals(previous.messages.get(0).id);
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
        List<Object> timeline=new ArrayList<>(messages);
        timeline.addAll(pendingImages);
        pageList(timeline,1,item->item instanceof ImageSend
                ? outgoingImage((ImageSend)item) : messageBubble((ChatMessage)item));
        if(follow){
            followNewMessage=false;
            scrollLatest(timeline.size());
        }
        else if(first>=0&&first<previous.messages.size()){
            String anchor=previous.messages.get(first).id;
            for(int i=0;i<messages.size();i++){
                if(anchor.equals(messages.get(i).id)){
                    ((LinearLayoutManager)frame.items.getLayoutManager()).scrollToPositionWithOffset(i,offset);
                    break;
                }
            }
        }
    }

    private View outgoingImage(ImageSend send){
        LinearLayout line=col();
        line.setGravity(Gravity.END);
        LinearLayout group=col();
        line.addView(group,new LinearLayout.LayoutParams(dp(190),-2));
        int position=0;
        for(String uri:send.previews()){
            ImageView picture=new ImageView(requireContext());
            picture.setBackground(shape(color(R.color.sb_tint),14));
            picture.setClipToOutline(true);
            picture.setScaleType(ImageView.ScaleType.CENTER_CROP);
            picture.setContentDescription(getString(R.string.sb_chat_image,++position));
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,dp(156));
            lp.topMargin=dp(4);
            group.addView(picture,lp);
            PageImageLoader.load(picture,uri,R.drawable.sb_image_loading);
        }
        if(!send.caption.isEmpty())add(group,body(send.caption),4);
        if(send.failed){
            TextView retry=button(getString(R.string.sb_chat_retry),false,()->vm.retryImages(itemId(),send));
            Conversation thread=state.chats.get(itemId());
            retry.setEnabled(thread!=null&&!thread.blocked());
            add(group,retry,4);
        }else if(send.sent){
            add(group,meta(getString(R.string.sb_chat_image_sent)),4);
        }else inlineLoading(group,4);
        return line;
    }

    private View messageBubble(ChatMessage message){
        LinearLayout row=col();
        row.setPadding(dp(4),dp(2),dp(4),dp(2));

        // 1. Tin nhắn hệ thống dạng Pill Badge căn giữa
        if("SYSTEM".equals(message.type)){
            row.setGravity(android.view.Gravity.CENTER);
            TextView notice=text(getString(R.string.sb_chat_system_notice,message.bubble.text,message.bubble.time),
                    11,R.color.sb_accent,false);
            notice.setGravity(android.view.Gravity.CENTER);
            notice.setBackground(shape(color(R.color.sb_tint),20));
            notice.setPadding(dp(12),dp(6),dp(12),dp(6));
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-2,-2);
            lp.topMargin=dp(6);
            lp.bottomMargin=dp(4);
            row.addView(notice,lp);
            return row;
        }

        // 2. Tin nhắn thường & Đính kèm ảnh
        boolean mine=message.bubble.mine;
        row.setGravity(mine?android.view.Gravity.END:android.view.Gravity.START);

        if(message.imagePositions.isEmpty()&&!message.hasLegacyImage()){
            add(row,bubble(message.bubble),2);
            return row;
        }

        // Khối ảnh đính kèm + chú thích đồng bộ căn lề
        LinearLayout mediaGroup=col();
        mediaGroup.setGravity(mine?android.view.Gravity.END:android.view.Gravity.START);
        List<Integer> positions=message.hasLegacyImage()?java.util.Collections.singletonList(0):message.imagePositions;
        for(int position:positions){
            View att=attachmentView(message,position,mine);
            LinearLayout.LayoutParams attLp=new LinearLayout.LayoutParams(-2,-2);
            attLp.topMargin=dp(4);
            mediaGroup.addView(att,attLp);
        }
        String caption=message.bubble.text;
        boolean imageOnly=caption==null||caption.trim().isEmpty()||"Hình ảnh".equalsIgnoreCase(caption.trim());
        View captionBubble=imageOnly?meta(message.bubble.time):bubble(message.bubble);
        LinearLayout.LayoutParams capLp=new LinearLayout.LayoutParams(-2,-2);
        capLp.topMargin=dp(4);
        mediaGroup.addView(captionBubble,capLp);

        LinearLayout.LayoutParams groupLp=new LinearLayout.LayoutParams(-2,-2);
        groupLp.topMargin=dp(2);
        row.addView(mediaGroup,groupLp);
        return row;
    }

    private View attachmentView(ChatMessage message,int position,boolean mine){
        LinearLayout imagePanel=col();
        imagePanel.setBackground(bubbleShape(mine));
        imagePanel.setClipToOutline(true);
        imagePanel.setElevation(dp(1));

        ImageView picture=new ImageView(requireContext());
        picture.setAdjustViewBounds(true);
        picture.setScaleType(ImageView.ScaleType.CENTER_CROP);

        int description=R.string.sb_chat_image;
        if("QR".equals(message.type)){
            description=R.string.sb_chat_qr_image;
        }else if("RECEIPT".equals(message.type)){
            description=R.string.sb_chat_receipt_image;
        }
        picture.setContentDescription(getString(description,position+1));
        picture.setImageResource(R.drawable.sb_image_loading);
        picture.setMinimumHeight(dp(96));
        picture.setMaxHeight(dp(220));
        imagePanel.addView(picture,new LinearLayout.LayoutParams(dp(190),-2));

        TextView unavailable=meta(getString(R.string.sb_chat_image_unavailable));
        if(mine)unavailable.setTextColor(0xd9ffffff);
        unavailable.setTag("image_unavailable");
        unavailable.setVisibility(View.GONE);
        add(imagePanel,unavailable,4);

        TextView retry=button(getString(R.string.sb_chat_retry),false,()->loadAttachment(message,position,picture,imagePanel));
        retry.setMinHeight(dp(36));
        retry.setTag("image_retry");
        retry.setVisibility(View.GONE);
        add(imagePanel,retry,4);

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
        if(cached!=null){showAttachment(message,position,picture,cached);return;}
        int edge=Math.max(dp(220),picture.getWidth());
        vm.loadChatImage(itemId(),message,position,bytes->decodeImage(bytes,!message.hasLegacyImage(),edge),(bitmap,error)->{
            if(!picture.isAttachedToWindow())return;
            if(bitmap!=null){
                images.put(key,bitmap);
                showAttachment(message,position,picture,bitmap);
            }else if(error==0){
                picture.setVisibility(View.GONE);
                unavailable.setVisibility(View.VISIBLE);
            }else{
                retry.setContentDescription(getString(error));
                retry.setVisibility(View.VISIBLE);
            }
        });
    }

    private void showAttachment(ChatMessage message,int position,ImageView picture,Bitmap bitmap){
        picture.setMinimumHeight(0);
        picture.setImageBitmap(bitmap);
        picture.setOnClickListener(view->{
            android.app.Dialog dialog=new android.app.Dialog(requireContext(),
                    android.R.style.Theme_Material_NoActionBar_Fullscreen);
            android.widget.FrameLayout canvas=new android.widget.FrameLayout(requireContext());
            canvas.setBackgroundColor(android.graphics.Color.BLACK);
            ImageView full=new ImageView(requireContext());
            full.setScaleType(ImageView.ScaleType.FIT_CENTER);
            full.setImageBitmap(bitmap);
            full.setContentDescription(picture.getContentDescription());
            canvas.addView(full,new android.widget.FrameLayout.LayoutParams(-1,-1));
            android.widget.ImageButton close=icon(R.drawable.sb_ic_close,getString(R.string.sb_filter_close),false,dialog::dismiss);
            close.setImageTintList(android.content.res.ColorStateList.valueOf(android.graphics.Color.WHITE));
            close.setBackgroundColor(android.graphics.Color.TRANSPARENT);
            canvas.addView(close,new android.widget.FrameLayout.LayoutParams(dp(48),dp(48),
                    android.view.Gravity.TOP|android.view.Gravity.END));
            androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(canvas,(v,insets)->{
                var bars=insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.systemBars()
                        |androidx.core.view.WindowInsetsCompat.Type.displayCutout());
                v.setPadding(bars.left,bars.top,bars.right,bars.bottom);
                return insets;
            });
            dialog.setContentView(canvas);
            dialog.setOnDismissListener(d->{if(viewer==dialog)viewer=null;});
            viewer=dialog;
            dialog.show();
            int edge=Math.min(1280,getResources().getDisplayMetrics().heightPixels);
            if(Math.max(bitmap.getWidth(),bitmap.getHeight())<edge){
                vm.loadChatImage(itemId(),message,position,bytes->decodeImage(bytes,!message.hasLegacyImage(),edge),
                        (large,error)->{if(viewer==dialog&&large!=null)full.setImageBitmap(large);});
            }
        });
    }

    @Override public void onDestroyView(){
        editing=false;
        observing=false;
        peerTyping=null;
        productHeader=null;
        if(viewer!=null)viewer.dismiss();
        viewer=null;
        replyBar = null;
        liveComposer=null;
        renderedHistory=null;
        renderedAttachment=null;
        followNewMessage=false;
        images.evictAll();
        super.onDestroyView();
    }
}
