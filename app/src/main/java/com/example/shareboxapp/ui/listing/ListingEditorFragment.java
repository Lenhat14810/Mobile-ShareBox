package com.example.shareboxapp.ui.listing;

import android.annotation.SuppressLint;
import android.Manifest;
import android.content.pm.PackageManager;
import android.graphics.Rect;
import androidx.core.content.FileProvider;
import java.io.File;
import java.io.IOException;
import android.net.Uri;
import android.os.Bundle;
import android.text.InputFilter;
import android.text.Editable;
import android.text.TextWatcher;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.*;
import androidx.activity.OnBackPressedCallback;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AlertDialog;
import androidx.core.view.OneShotPreDrawListener;
import androidx.core.view.ViewCompat;
import com.example.shareboxapp.R;
import com.example.shareboxapp.data.ListingFilters.Condition;
import com.example.shareboxapp.ui.Page;
import com.example.shareboxapp.ui.components.ShareBoxSheet;
import com.example.shareboxapp.data.supabase.api.ApiFailure;
import com.example.shareboxapp.data.supabase.api.RecommendationsApi;
import com.example.shareboxapp.ui.messaging.BoxChatDraftImage;
import java.time.LocalDate;
import java.util.*;
import static com.example.shareboxapp.data.Models.*;

public final class ListingEditorFragment extends Page {
    private static final Condition[] CONDITIONS=Condition.values();
    private static final String[] CONDITION_LABELS=Arrays.stream(CONDITIONS).map(c->c.label).toArray(String[]::new);

    private LinearLayout categoryOptions;
    private TextView suggestAction;
    private EditText listingName, listingDescription;
    private boolean suggesting, pendingCover;
    private int coverRevision;
    private final Runnable autoSuggest = () -> {
        if (pendingCover && frame != null && vm.listingCategories().getValue() != null) {
            suggestFromCover();
        }
    };
    private boolean observingCategories;
    private static final String PENDING_CAPTURE = "pendingCapture";
    private final ActivityResultLauncher<String> photos = registerForActivityResult(
            new ActivityResultContracts.GetMultipleContents(), this::addImages);
    private final ActivityResultLauncher<Uri> camera = registerForActivityResult(
            new ActivityResultContracts.TakePicture(), success -> {
                String name = memory.getString(PENDING_CAPTURE);
                memory.remove(PENDING_CAPTURE);
                if (name == null) return;
                File photo = new File(photoDirectory(), name);
                if (success && photo.length() > 0 && frame != null && images().size() < 8) {
                    addImages(Collections.singletonList(photoUri(photo)));
                } else {
                    discardCapture(photo);
                    if (success && frame != null) shortNote(getString(R.string.sb_camera_failed));
                }
            });
    private final ActivityResultLauncher<String> cameraPermission = registerForActivityResult(
            new ActivityResultContracts.RequestPermission(), allowed -> {
                if (frame == null) return;
                if (allowed) takePhoto();
                else shortNote(getString(R.string.sb_camera_permission));
            });

    private void addImages(List<Uri> uris) {
        if (frame == null || uris.isEmpty()) return;
        ArrayList<String> files = images();
        for (Uri uri : uris) {
            if (files.size() < 8 && !files.contains(uri.toString())) files.add(uri.toString());
        }
        updatePhotos(files);
    }

    private void updatePhotos(ArrayList<String> files) {
        List<String> previous = images();
        String oldCover = previous.isEmpty() ? null : previous.get(0);
        String newCover = files.isEmpty() ? null : files.get(0);
        memory.putStringArrayList("photos", files);
        if (itemId() == 0 && !Objects.equals(oldCover, newCover)) {
            resetSuggestion();
            pendingCover = newCover != null;
        }
        refresh();
        scheduleSuggestion();
    }

    private void resetSuggestion() {
        coverRevision++;
        pendingCover = suggesting = false;
        if (frame != null) frame.content.removeCallbacks(autoSuggest);
    }

    private void scheduleSuggestion() {
        if (!pendingCover || frame == null) return;
        frame.content.removeCallbacks(autoSuggest);
        frame.content.postDelayed(autoSuggest, 250);
    }

    private void selectSource() {
        if (saving || memory.containsKey(PENDING_CAPTURE)) return;
        ShareBoxSheet sheet = new ShareBoxSheet(this, R.string.sb_listing_add_images);
        LinearLayout header = row();
        weight(header, text(getString(R.string.sb_listing_add_images), 21, R.color.sb_ink, true));
        header.addView(icon(R.drawable.sb_ic_close, getString(R.string.sb_filter_close), false, sheet::dismiss));
        add(sheet.body(), header, 0);
        imageSourceRow(sheet, R.drawable.sb_ic_camera, R.string.sb_image_camera, () -> {
            if (requireContext().checkSelfPermission(Manifest.permission.CAMERA)
                    == PackageManager.PERMISSION_GRANTED) {
                takePhoto();
            } else {
                cameraPermission.launch(Manifest.permission.CAMERA);
            }
        });
        imageSourceRow(sheet, R.drawable.sb_ic_image, R.string.sb_image_gallery, () -> {
            try {
                photos.launch("image/*");
            } catch (android.content.ActivityNotFoundException | SecurityException error) {
                shortNote(getString(R.string.sb_gallery_unavailable));
            }
        });
        sheet.show();
    }

    private void imageSourceRow(ShareBoxSheet sheet, int drawable, int label, Runnable launch) {
        LinearLayout card = row();
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setPadding(dp(16), dp(16), dp(16), dp(16));
        ImageView symbol = new ImageView(requireContext());
        symbol.setImageResource(drawable);
        symbol.setColorFilter(color(R.color.sb_accent));
        symbol.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(dp(24), dp(24));
        size.setMarginEnd(dp(14));
        card.addView(symbol, size);
        weight(card, text(getString(label), 16, R.color.sb_ink, true));
        click(card, R.drawable.sb_card, getResources().getDimension(R.dimen.sb_corner), () -> {
            sheet.dismiss();
            launch.run();
        });
        add(sheet.body(), card, 12);
    }

    private File photoDirectory() {
        return new File(requireContext().getCacheDir(), "listing-photos");
    }

    private Uri photoUri(File photo) {
        return FileProvider.getUriForFile(requireContext(),
                requireContext().getPackageName() + ".listing.photos", photo);
    }

    private void takePhoto() {
        File file = null;
        try {
            File directory = photoDirectory();
            if (!directory.isDirectory() && !directory.mkdirs()) throw new IOException();
            file = File.createTempFile("listing-", ".jpg", directory);
            memory.putString(PENDING_CAPTURE, file.getName());
            camera.launch(photoUri(file));
        } catch (IOException | android.content.ActivityNotFoundException | IllegalArgumentException | SecurityException error) {
            memory.remove(PENDING_CAPTURE);
            if (file != null) discardCapture(file);
            shortNote(getString(R.string.sb_camera_failed));
        }
    }

    private void discardCapture(File file) {
        if (file.exists() && !file.delete()) file.deleteOnExit();
    }

    private void releaseImage(String source) {
        Uri uri = Uri.parse(source);
        if ((requireContext().getPackageName() + ".listing.photos").equals(uri.getAuthority())) {
            String name = uri.getLastPathSegment();
            if (name != null && name.startsWith("listing-") && !name.contains("/")) {
                discardCapture(new File(photoDirectory(), name));
            }
        }
    }

    private AlertDialog discardDialog;
    private boolean saving;
    public ListingEditorFragment(){super(R.layout.screen_create_product);}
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
                .setPositiveButton(R.string.sb_discard_listing,(dialog,which)->{
                    if (!saving) for (String image : images()) releaseImage(image);
                    leave.run();
                })
                .create();
        discardDialog.setOnDismissListener(dialog->discardDialog=null);
        discardDialog.show();
    }
    @Override public void onDestroyView(){
        if(discardDialog!=null)discardDialog.dismiss();
        observingCategories=false;
        suggestAction=null;
        listingName=listingDescription=null;
        resetSuggestion();
        categoryOptions=null;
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
        String savedCondition=memory.getString("listing_condition");
        return textChanged("name",p==null?"":p.name)
                ||textChanged("description",p==null?"":p.description)
                ||textChanged("area",p==null?state.profile.area:p.location)
                ||textChanged("deposit",p==null||p.deposit==0?"":Long.toString(p.deposit))
                ||textChanged("price",p==null||p.rate==0?"":Long.toString(p.rate))
                ||(memory.containsKey("listing_category_id")&&!Objects.equals(
                            memory.getString("listing_category_id"),initialLiveCategory(p)))
                ||(savedCondition!=null&&!Condition.valueOf(savedCondition).label.equals(p==null?Condition.NEW.label:p.condition))
                ||!images().equals(p==null?Collections.emptyList():p.images);
    }
    private boolean textChanged(String key,String initial){
        return !memory.getString(key,initial).trim().equals(initial.trim());
    }
    private String initialLiveCategory(Product p){
        var options=vm.listingCategories().getValue();
        if(p==null||options==null)return null;
        for(var category:options.names.entrySet())if(p.category.equals(category.getValue()))return category.getKey();
        return null;
    }
    private String selectedLiveCategory(Product p){
        return memory.getString("listing_category_id",initialLiveCategory(p));
    }
    private void updateSuggestionAction() {
        if (suggestAction == null) return;
        actionLoading(suggestAction, suggesting);
        boolean enabled = !suggesting && !saving && !images().isEmpty();
        suggestAction.setEnabled(enabled);
        suggestAction.setAlpha(enabled ? 1f : 0.5f);
    }

    private static int suggestionError(Exception error) {
        if (error instanceof java.io.InterruptedIOException) return R.string.sb_listing_ai_timeout;
        if (error instanceof ApiFailure) {
            switch (((ApiFailure) error).status) {
                case 400:
                case 422: return R.string.sb_listing_ai_image;
                case 429: return R.string.sb_listing_ai_limit;
                case 504: return R.string.sb_listing_ai_timeout;
                default: break;
            }
        }
        return R.string.sb_listing_ai_error;
    }

    private void suggestFromCover() {
        if (suggesting || saving || images().isEmpty() || suggestAction == null) return;
        pendingCover = false;
        frame.content.removeCallbacks(autoSuggest);
        var options = vm.listingCategories().getValue();
        if (options == null || options.errorMessage != 0 || options.names.isEmpty()) {
            shortNote(getString(R.string.sb_listing_ai_categories));
            return;
        }
        var auth = host.authSession();
        var account = auth.current().account;
        if (account == null) {
            shortNote(getString(R.string.sb_auth_session_expired));
            return;
        }
        var screen = frame;
        var app = requireContext().getApplicationContext();
        var categories = new ArrayList<>(options.names.values());
        var cover = images().get(0);
        int revision = coverRevision;
        suggesting = true;
        updateSuggestionAction();
        auth.loadRead(account.id, token -> {
            byte[] jpeg = BoxChatDraftImage.classificationJpeg(app, Uri.parse(cover));
            return RecommendationsApi.classify(token, jpeg, categories);
        }, (result, error) -> {
            if (!isAdded() || frame == null || frame != screen || revision != coverRevision) return;
            suggesting = false;
            updateSuggestionAction();
            if (error != null || result == null) {
                shortNote(getString(suggestionError(error)));
                return;
            }
            // Read the live inputs, including edits made while the request was in flight.
            boolean filled = false;
            if (listingName.length() == 0) {
                listingName.setText(result.name);
                filled = true;
            }
            if (listingDescription.length() == 0) {
                listingDescription.setText(result.description);
                filled = true;
            }
            var current = vm.listingCategories().getValue();
            if (current != null && selectedLiveCategory(null) == null) {
                for (var entry : current.names.entrySet()) {
                    if (!result.category.equals(entry.getValue())) continue;
                    memory.putString("listing_category_id", entry.getKey());
                    renderCategoryOptions();
                    filled = true;
                    break;
                }
            }
            shortNote(getString(filled ? R.string.sb_listing_ai_done : R.string.sb_listing_ai_preserved));
        });
    }

    private void renderCategoryOptions(){
        if(categoryOptions==null)return;
        categoryOptions.removeAllViews();
        var options=vm.listingCategories().getValue();
        if(options==null){
            inlineLoading(categoryOptions,6);
            return;
        }
        if(options.errorMessage!=0||options.names.isEmpty()){
            TextView message=meta(getString(options.unavailableMessage()));
            message.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
            add(categoryOptions,message,6);
            add(categoryOptions,button(getString(R.string.sb_listing_categories_retry),false,vm::refreshListingCategories),6);
            return;
        }
        List<String> ids=new ArrayList<>(options.names.keySet());
        int selected=ids.indexOf(selectedLiveCategory(product()));
        statusFilters(categoryOptions,options.names.values().toArray(new String[0]),selected,i->{
            memory.putString("listing_category_id",ids.get(i));
            renderCategoryOptions();
        });
    }
    private ArrayList<String> images(){
        ArrayList<String> value=memory.getStringArrayList("photos");
        Product p=product();
        return value!=null?new ArrayList<>(value):new ArrayList<>(p==null?Collections.emptyList():p.images);
    }
    @Override protected void render(){
        Product p=product();
        if(itemId()!=0&&(p==null||!p.own||p.status==Status.REMOVED)){
            missing(getString(R.string.sb_listing_edit_unavailable));
            return;
        }
        String title=p==null?screenTitle():"Chỉnh sửa tin";
        TextView heading=header(title);
        ViewCompat.setAccessibilityHeading(heading,true);
        ViewCompat.setAccessibilityPaneTitle(requireView(),title);
        if(p==null)focusHeadingFromCreateButton(heading);
        if(memory.getBoolean("saved")){
            categoryOptions=null;
            note(frame.content,p==null?"Đăng tin thành công! Tin của bạn đang hiển thị trong Khám phá.":"Đã lưu thay đổi của sản phẩm.",R.color.sb_success);
            footer("Xem sản phẩm của tôi",true,()->open(R.id.my_products));
            return;
        }
        LinearLayout view=frame.content;
        add(view,title(getString(R.string.sb_listing_images)),0);
        gallery(p);
        if (p == null) {
            suggestAction = textAction(getString(R.string.sb_listing_ai), this::suggestFromCover);
            addAction(view, suggestAction, 0);
            FrameLayout slot = (FrameLayout) suggestAction.getParent();
            slot.getLayoutParams().width = LinearLayout.LayoutParams.WRAP_CONTENT;
            slot.getLayoutParams().height = LinearLayout.LayoutParams.WRAP_CONTENT;
            suggestAction.getLayoutParams().width = FrameLayout.LayoutParams.WRAP_CONTENT;
            slot.setVisibility(images().isEmpty() ? View.GONE : View.VISIBLE);
            updateSuggestionAction();
        }
        EditText name=draft(view,"Tên sản phẩm","Ví dụ: Máy ảnh Canon EOS 200D","name",p==null?"":p.name,InputType.TYPE_CLASS_TEXT,1);
        TextView nameError=validationMessage(view,name);
        EditText desc=draft(view,"Mô tả","Tình trạng, phụ kiện đi kèm, lưu ý khi sử dụng…","description",p==null?"":p.description,InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_MULTI_LINE,3);
        TextView descError=validationMessage(view,desc);
        listingName=name;
        listingDescription=desc;
        Condition previous=p==null?Condition.NEW:Condition.fromStored(p.condition);
        String savedCondition=memory.getString("listing_condition");
        int condition=savedCondition==null?(previous==null?-1:previous.ordinal()):
                Condition.valueOf(savedCondition).ordinal();
        add(view,body("Danh mục"),14);
        categoryOptions=col();
        add(view,categoryOptions,0);
        if(!observingCategories){
            observingCategories=true;
            vm.listingCategories().observe(getViewLifecycleOwner(), options -> {
                renderCategoryOptions();
                if (options != null) scheduleSuggestion();
            });
            vm.refreshListingCategories();
        }
        renderCategoryOptions();
        add(view,body("Tình trạng sản phẩm"),14);
        conditionButtons(view,condition);
        EditText area=draft(view,"Khu vực","Thủ Đức, TP.HCM","area",p==null?state.profile.area:p.location,InputType.TYPE_CLASS_TEXT,1);
        LinearLayout fees=panel();add(fees,title("Giá thuê"),0);
        EditText price=draft(fees,"Giá thuê mỗi ngày (đ)","250.000","price",p==null||p.rate==0?"":""+p.rate,InputType.TYPE_CLASS_NUMBER,1);
        TextView priceError=validationMessage(fees,price);
        EditText deposit=draft(fees,"Tiền đặt cọc (tùy chọn)","Không cần cọc","deposit",p==null||p.deposit==0?"":""+p.deposit,InputType.TYPE_CLASS_NUMBER,1);
        TextView depositError=validationMessage(fees,deposit);
        add(fees,meta("Tiền cọc hiển thị riêng, hoàn lại khi trả đồ."),6);
        add(view,fees,14);
        View saveProgress=inlineLoading(frame.footer,0);
        saveProgress.setVisibility(saving?View.VISIBLE:View.GONE);
        footer(p==null?"Đăng tin":"Lưu thay đổi",true,()->{
            if(saving)return;
            boolean invalidName=value(name).isEmpty();
            boolean invalidDescription=value(desc).isEmpty();
            boolean invalidPrice=amount(price)<=0;
            boolean invalidDeposit=!value(deposit).isEmpty()&&!digits(deposit.getText()).matches("[0-9]{1,9}");
            showValidation(nameError,invalidName?"Vui lòng nhập tên sản phẩm":null);
            showValidation(descError,invalidDescription?getString(R.string.sb_listing_description_required):null);
            showValidation(priceError,invalidPrice?"Nhập giá thuê mỗi ngày":null);
            showValidation(depositError,invalidDeposit?getString(R.string.sb_listing_invalid_deposit):null);
            if(invalidName||invalidDescription||invalidPrice||invalidDeposit){
                EditText first=invalidName?name:invalidDescription?desc:invalidPrice?price:deposit;
                TextView message=invalidName?nameError:invalidDescription?descError:invalidPrice?priceError:depositError;
                first.requestFocus();
                message.post(()->{
                    if(message.isAttachedToWindow()){
                        first.requestRectangleOnScreen(new Rect(0,0,first.getWidth(),
                                first.getHeight()+message.getHeight()+dp(4)),true);
                    }
                });
                return;
            }
            var options=vm.listingCategories().getValue();
            String categoryId=selectedLiveCategory(p);
            String categoryName=options==null?null:options.names.get(categoryId);
            if(categoryName==null){
                if(options!=null)shortNote(getString(options.unavailableMessage()));
                return;
            }
            List<String> selectedImages=images();
            Art art=p==null?art(categoryName):p.art;
            Product result=new Product(p==null?vm.nextProduct():p.id,value(name),art,amount(price),amount(deposit),
                    value(area).isEmpty()?state.profile.area:value(area),1,p==null?state.profile.name:p.owner,
                    categoryName,p!=null&&savedCondition==null?p.condition:CONDITIONS[condition].label,
                    value(desc),true,p==null?Status.ACTIVE:p.status,
                    p==null?LocalDate.now():p.posted,p==null?0:p.goodReviews,p==null?0:p.rentals,selectedImages,p==null?"":p.note);
            keyboardHide(name);
            if(p==null&&!memory.containsKey("create_id"))memory.putString("create_id",UUID.randomUUID().toString());
            var requestFrame=frame;
            resetSuggestion();
            saving=true;
            updateSuggestionAction();
            saveProgress.setVisibility(View.VISIBLE);
            vm.saveLiveListing(result,p==null?memory.getString("create_id"):null,categoryId,false,requireContext().getContentResolver(),error->{
                saving=false;
                if(frame!=requestFrame)return;
                updateSuggestionAction();
                saveProgress.setVisibility(View.GONE);
                if(error!=0){shortNote(getString(error));return;}
                for(String image : selectedImages) releaseImage(image);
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
        if("price".equals(key)||"deposit".equals(key))formatAmount(field,key);
        else watch(field,s->memory.putString(key,s));
        return field;
    }

    private static String digits(CharSequence text){
        return text.toString().replace(".","");
    }

    private static long amount(EditText field){
        String raw=digits(field.getText());
        return raw.matches("[0-9]{1,9}")?Long.parseLong(raw):0L;
    }

    private void formatAmount(EditText field,String key){
        field.setKeyListener(android.text.method.DigitsKeyListener.getInstance("0123456789."));
        field.setRawInputType(InputType.TYPE_CLASS_NUMBER);
        field.setFilters(new InputFilter[]{(src,start,end,dest,left,right)->{
            int count=digits(dest).length()-digits(dest.subSequence(left,right)).length()
                    +digits(src.subSequence(start,end)).length();
            return count<=9||start==end?null:dest.subSequence(left,right);
        }});
        TextWatcher formatter=new TextWatcher(){
            private boolean formatting,backspaceGroup;
            private int cursor;

            @Override public void beforeTextChanged(CharSequence s,int start,int count,int after){
                if(formatting)return;
                backspaceGroup=count==1&&after==0&&start>0&&s.charAt(start)=='.'
                        &&field.getSelectionStart()==start+1;
            }
            @Override public void onTextChanged(CharSequence s,int start,int before,int count){
                if(!formatting)cursor=start+count;
            }
            @Override public void afterTextChanged(Editable text){
                if(formatting)return;
                String raw=digits(text);
                int left=digits(text.subSequence(0,Math.min(cursor,text.length()))).length();
                if(backspaceGroup&&left>0){
                    raw=raw.substring(0,left-1)+raw.substring(left);
                    left--;
                }
                StringBuilder display=new StringBuilder();
                int caret=0;
                for(int i=0;i<raw.length();i++){
                    if(i>0&&(raw.length()-i)%3==0)display.append('.');
                    display.append(raw.charAt(i));
                    if(i<left)caret=display.length();
                }
                memory.putString(key,raw);
                if(display.toString().contentEquals(text))return;
                formatting=true;
                try{
                    text.replace(0,text.length(),display);
                    field.setSelection(Math.min(caret,text.length()));
                }finally{formatting=false;}
            }
        };
        field.addTextChangedListener(formatter);
        field.setText(field.getText().toString());
        field.setSelection(field.length());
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
        row.setGravity(Gravity.TOP);
        if(photos.size()<8){
            View addImage=getLayoutInflater().inflate(R.layout.component_listing_add_image,row,false);
            click(addImage,R.drawable.sb_card,this::selectSource);
            row.addView(addImage);
        }
        for(int i=0;i<photos.size();i++){
            final int index=i;
            addPhoto(row,p==null?Art.CAMERA:p.art,photos.get(i),index+1,()->{
                releaseImage(photos.remove(index));
                updatePhotos(photos);
            });
        }
        scroll.addView(row);add(frame.content,scroll,6);
    }
    private void addPhoto(LinearLayout row,Art art,String uri,int number,Runnable action){
        LinearLayout column=new LinearLayout(requireContext());
        column.setOrientation(LinearLayout.VERTICAL);
        FrameLayout thumbnail=new FrameLayout(requireContext());
        thumbnail.setBackground(shape(color(R.color.sb_paper),12));
        thumbnail.setClipToOutline(true);
        ImageView img=new ImageView(requireContext());
        img.setScaleType(ImageView.ScaleType.CENTER_CROP);
        load(img,uri,artId(art));
        thumbnail.addView(img,new FrameLayout.LayoutParams(-1,-1));
        FrameLayout remove=new FrameLayout(requireContext());
        remove.setContentDescription(getString(R.string.sb_listing_remove_preview,number));
        remove.setOnClickListener(v->action.run());
        remove.setFocusable(true);
        ImageView cross=new ImageView(requireContext());
        cross.setImageResource(R.drawable.sb_ic_close);
        cross.setColorFilter(color(R.color.sb_ink));
        cross.setBackground(shape(color(R.color.sb_paper),100));
        cross.setPadding(dp(2),dp(2),dp(2),dp(2));
        cross.setElevation(dp(2));
        FrameLayout.LayoutParams corner=new FrameLayout.LayoutParams(dp(24),dp(24),Gravity.TOP|Gravity.END);
        corner.topMargin=dp(5);
        corner.setMarginEnd(dp(5));
        remove.addView(cross,corner);
        thumbnail.addView(remove,new FrameLayout.LayoutParams(dp(48),dp(48),Gravity.TOP|Gravity.END));
        column.addView(thumbnail,new LinearLayout.LayoutParams(-1,dp(82)));
        TextView caption=meta(getString(R.string.sb_image_position,number));
        caption.setGravity(Gravity.CENTER);
        add(column,caption,4);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(dp(86),-2);
        if(row.getChildCount()>0)lp.setMarginStart(dp(8));
        row.addView(column,lp);
    }
}
