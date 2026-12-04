package com.example.shareboxapp;

import android.accessibilityservice.AccessibilityServiceInfo;
import android.app.UiAutomation;
import android.content.Intent;
import android.content.res.Configuration;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import android.util.Log;
import android.graphics.Rect;
import android.view.accessibility.AccessibilityManager;
import android.view.accessibility.AccessibilityNodeInfo;
import androidx.recyclerview.widget.RecyclerView;
import androidx.test.ext.junit.rules.ActivityScenarioRule;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.IOException;
import java.util.concurrent.TimeoutException;
import java.util.function.Predicate;
import org.junit.Rule;
import org.junit.Test;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeTrue;

public final class ExploreTalkBackTest {
    private static final String TAG="ShareBoxTalkBackCheck";
    private static final String CAMERA="Máy ảnh Canon EOS 200D";
    private static final String PREVIOUS="Ảnh trước của "+CAMERA;
    private static final String NEXT="Ảnh tiếp theo của "+CAMERA;
    private static final String CREATE="Đăng tin mới";
    @Rule public final ActivityScenarioRule<MainActivity> activity=new ActivityScenarioRule<>(MainActivity.class);
    private UiAutomation automation;
    private int gestureId;
    private boolean traceSpeech;
    private String theme;

    @Test public void carouselAndCreateWorkWithTalkBackInBothThemes() throws TimeoutException {
        assumeTrue("Use the emulator TalkBack runner",
                "true".equals(InstrumentationRegistry.getArguments().getString("emulatorTouch")));
        var instrumentation=InstrumentationRegistry.getInstrumentation();
        var manager=instrumentation.getTargetContext().getSystemService(AccessibilityManager.class);
        assumeTrue("Enable TalkBack touch exploration",manager!=null&&manager.isTouchExplorationEnabled()
                &&manager.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_SPOKEN).stream()
                .anyMatch(service->service.getResolveInfo().serviceInfo.packageName.equals("com.google.android.marvin.talkback")));
        ShareBoxInstrumentedTest.requireSession(activity.getScenario(),true);
        automation=instrumentation.getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES);
        traceSpeech="true".equals(InstrumentationRegistry.getArguments().getString("traceSpeech"));
        try{
            if(traceSpeech)enableSpeechTrace();
            verifyTheme(false);
            verifyTheme(true);
        }finally{
            activity.getScenario().onActivity(a->a.dark(false));
        }
    }

    private void enableSpeechTrace() throws TimeoutException {
        activity.getScenario().onActivity(a->a.startActivity(new Intent().setClassName(
                "com.google.android.marvin.talkback","com.android.talkback.TalkBackPreferencesActivity")));
        openPreference("Advanced settings");
        openPreference("Developer settings");
        openPreference("Display speech output");
        openPreference("Log output level");
        openPreference("VERBOSE");
        openPreference("Yes, enable verbose logging");
        awaitNode(n->"VERBOSE".contentEquals(value(n.getText())));
        for(int attempt=0;attempt<5;attempt++){
            var root=automation.getRootInActiveWindow();
            if(root!=null&&"com.example.shareboxapp".contentEquals(value(root.getPackageName())))break;
            runShell("input keyevent KEYCODE_BACK");
            SystemClock.sleep(380);
        }
        awaitNode(n->"com.example.shareboxapp".contentEquals(value(n.getPackageName())));
        Log.i(TAG,"TalkBack speech tracing enabled");
    }

    private void runShell(String command) {
        try(var output=new ParcelFileDescriptor.AutoCloseInputStream(automation.executeShellCommand(command))){
            assertEquals("Could not send "+command,-1,output.read());
        }catch(IOException e){
            throw new AssertionError("Could not send "+command,e);
        }
    }

    private void openPreference(String title) throws TimeoutException {
        for(int attempt=0;attempt<8;attempt++){
            var root=automation.getRootInActiveWindow();
            var label=find(root,n->title.contentEquals(value(n.getText())));
            if(label!=null){
                var clickable=label;
                while(clickable!=null&&!clickable.isClickable())clickable=clickable.getParent();
                assertTrue("Could not activate TalkBack preference "+title,clickable!=null
                        &&clickable.performAction(AccessibilityNodeInfo.ACTION_CLICK));
                automation.waitForIdle(300,5000);
                return;
            }
            var scroll=find(root,n->n.getActionList().contains(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD));
            if(scroll!=null)scroll.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD);
            SystemClock.sleep(340);
        }
        throw new AssertionError("Could not find TalkBack preference "+title);
    }

    private void verifyTheme(boolean dark) throws TimeoutException {
        theme=dark?"dark":"light";
        Log.i(TAG,dark?"DARK":"LIGHT");
        activity.getScenario().onActivity(a->{a.reset(R.id.home);a.dark(dark);});
        awaitNode(n->(dark?"Chế độ sáng":"Chế độ tối").contentEquals(value(n.getContentDescription())));
        activity.getScenario().onActivity(a->{
            assertEquals(320,a.getResources().getConfiguration().screenWidthDp);
            assertEquals(dark?Configuration.UI_MODE_NIGHT_YES:Configuration.UI_MODE_NIGHT_NO,
                    a.getResources().getConfiguration().uiMode&Configuration.UI_MODE_NIGHT_MASK);
            a.openTab(R.id.explore);
        });
        awaitNode(id("items"));
        activity.getScenario().onActivity(a->((RecyclerView)a.findViewById(R.id.items)).scrollToPosition(4));
        automation.waitForIdle(350,6000);
        verifyCarousel("grid");
        activity.getScenario().onActivity(a->((RecyclerView)a.findViewById(R.id.items)).scrollToPosition(0));
        awaitNode(description("Dạng danh sách")).performAction(AccessibilityNodeInfo.ACTION_CLICK);
        automation.waitForIdle(350,6000);
        activity.getScenario().onActivity(a->((RecyclerView)a.findViewById(R.id.items)).scrollToPosition(4));
        automation.waitForIdle(350,6000);
        verifyCarousel("list");

        mark("Explore tab");
        focus(id("nav_explore"));
        mark("Next item to Create");
        gesture("right",0,0);
        var create=awaitNode(focused(id("nav_create")));
        assertEquals(CREATE,value(create.getContentDescription()));
        assertEquals("android.widget.ImageButton",value(create.getClassName()));
        recordSpeech("create-button");
        mark("Next item to Messages");
        gesture("right",0,0);
        awaitNode(focused(id("nav_chat")));
        mark("Previous item to Create");
        gesture("left",0,0);
        awaitNode(focused(id("nav_create")));
        mark("Open listing creation");
        activate(id("nav_create"));
        var entry=awaitNode(focused(n->n.isHeading()&&CREATE.contentEquals(value(n.getText()))));
        Log.i(TAG,"Create screen focus "+nodeLabel(entry));
        recordSpeech("create-heading");
    }

    private void verifyCarousel(String mode) {
        mark(mode+" Previous on first image");
        assertEquals("Ảnh 1 trên 4",value(focus(description(PREVIOUS)).getStateDescription()));
        if("grid".equals(mode))recordSpeech("previous-button");
        mark(mode+" activate Previous");
        activate(description(PREVIOUS));
        assertPosition(PREVIOUS,4);
        if("grid".equals(mode))recordSpeech("previous-wrap");
        mark(mode+" Next on last image");
        assertEquals("Ảnh 4 trên 4",value(focus(description(NEXT)).getStateDescription()));
        if("grid".equals(mode))recordSpeech("next-button");
        mark(mode+" activate Next");
        activate(description(NEXT));
        assertPosition(NEXT,1);
        if("grid".equals(mode))recordSpeech("next-wrap");
        mark(mode+" activate Next again");
        activate(description(NEXT));
        assertPosition(NEXT,2);
        focus(description(PREVIOUS));
        mark(mode+" restore first image");
        activate(description(PREVIOUS));
        assertPosition(PREVIOUS,1);
    }

    private void assertPosition(String arrow,int index){
        String position="Ảnh "+index+" trên 4";
        awaitNode(focused(description(arrow)).and(n->position.contentEquals(value(n.getStateDescription()))));
        awaitNode(id("nav_explore").and(AccessibilityNodeInfo::isSelected));
        Log.i(TAG,"Focus and state "+arrow+" / "+position);
    }

    private AccessibilityNodeInfo focus(Predicate<AccessibilityNodeInfo> match){
        var node=awaitNode(match);
        assertTrue("Could not focus "+nodeLabel(node),node.isAccessibilityFocused()
                ||node.performAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS));
        return awaitNode(focused(match));
    }

    private void activate(Predicate<AccessibilityNodeInfo> match){
        var node=focus(match);
        Rect bounds=new Rect();
        node.getBoundsInScreen(bounds);
        gesture("double-tap",bounds.centerX(),bounds.centerY());
    }

    private void gesture(String name,int x,int y){
        // The host runner sends the gesture through the emulator's touchscreen.
        Log.i(TAG,"GESTURE "+(++gestureId)+" "+name+" "+x+" "+y);
    }

    private void recordSpeech(String step){
        if(!traceSpeech)return;
        SystemClock.sleep(550);
        Log.i(TAG,"CAPTURE "+theme+"-"+step);
        SystemClock.sleep(700);
    }

    private void mark(String step){
        SystemClock.sleep(950);
        Log.i(TAG,"STEP "+step);
    }

    private Predicate<AccessibilityNodeInfo> id(String id){
        return n->("com.example.shareboxapp:id/"+id).equals(n.getViewIdResourceName());
    }

    private Predicate<AccessibilityNodeInfo> description(String description){
        return n->description.contentEquals(value(n.getContentDescription()));
    }

    private Predicate<AccessibilityNodeInfo> focused(Predicate<AccessibilityNodeInfo> match){
        return match.and(AccessibilityNodeInfo::isAccessibilityFocused);
    }

    private AccessibilityNodeInfo awaitNode(Predicate<AccessibilityNodeInfo> match){
        for(int attempt=0;attempt<42;attempt++){
            var node=find(automation.getRootInActiveWindow(),match);
            if(node!=null)return node;
            SystemClock.sleep(150);
        }
        throw new AssertionError("Expected node did not appear. Focused node: "
                +nodeLabel(automation.findFocus(AccessibilityNodeInfo.FOCUS_ACCESSIBILITY)));
    }

    private AccessibilityNodeInfo find(AccessibilityNodeInfo node,Predicate<AccessibilityNodeInfo> match){
        if(node==null)return null;
        if(node.isVisibleToUser()&&match.test(node))return node;
        for(int i=0;i<node.getChildCount();i++){
            var result=find(node.getChild(i),match);
            if(result!=null)return result;
        }
        return null;
    }

    private String nodeLabel(AccessibilityNodeInfo node){
        if(node==null)return "none";
        return node.getViewIdResourceName()+" "+value(node.getText())+" "+value(node.getContentDescription())+" "+value(node.getStateDescription());
    }

    private CharSequence value(CharSequence text){
        return text==null?"":text;
    }
}

