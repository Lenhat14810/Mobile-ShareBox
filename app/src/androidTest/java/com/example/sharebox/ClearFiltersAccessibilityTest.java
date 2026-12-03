package com.example.shareboxapp;

import android.accessibilityservice.AccessibilityServiceInfo;
import android.app.UiAutomation;
import android.content.res.Configuration;
import android.os.SystemClock;
import android.view.accessibility.AccessibilityManager;
import android.view.accessibility.AccessibilityNodeInfo;
import androidx.test.ext.junit.rules.ActivityScenarioRule;
import androidx.test.platform.app.InstrumentationRegistry;
import java.util.function.Predicate;
import org.junit.Rule;
import org.junit.Test;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeTrue;

public final class ClearFiltersAccessibilityTest {
    @Rule public final ActivityScenarioRule<MainActivity> activity=new ActivityScenarioRule<>(MainActivity.class);
    private UiAutomation automation;

    @Test public void clearFiltersRestoresTalkBackFocusInBothThemes() throws java.util.concurrent.TimeoutException {
        ShareBoxInstrumentedTest.requireSession(activity.getScenario(),true);
        var instrumentation=InstrumentationRegistry.getInstrumentation();
        var manager=instrumentation.getTargetContext().getSystemService(AccessibilityManager.class);
        assumeTrue("Enable TalkBack before running this test",manager!=null&&manager.isTouchExplorationEnabled()
                &&manager.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_SPOKEN).stream()
                .anyMatch(service->service.getResolveInfo().serviceInfo.packageName.equals("com.google.android.marvin.talkback")));
        automation=instrumentation.getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES);
        try{
            verifyClearFilters(false);
            verifyClearFilters(true);
        }finally{
            activity.getScenario().onActivity(a->a.dark(false));
        }
    }

    private void verifyClearFilters(boolean dark) throws java.util.concurrent.TimeoutException {
        activity.getScenario().onActivity(a->{a.reset(R.id.home);a.dark(dark);});
        awaitNode(n->(dark?"Chế độ sáng":"Chế độ tối").contentEquals(description(n)));
        click(awaitNode(n->"com.example.shareboxapp:id/nav_explore".equals(n.getViewIdResourceName())));
        activity.getScenario().onActivity(a->assertTrue(
                (a.getResources().getConfiguration().uiMode&Configuration.UI_MODE_NIGHT_MASK)==
                        (dark?Configuration.UI_MODE_NIGHT_YES:Configuration.UI_MODE_NIGHT_NO)));

        selectPriceFilter();
        var clear=awaitNode(n->"Xóa bộ lọc".contentEquals(text(n)));
        focus(clear);
        click(clear);
        awaitNode(n->"Tất cả".contentEquals(text(n))&&n.isSelected()&&n.isAccessibilityFocused());
        assertNull(find(automation.getRootInActiveWindow(),n->"Xóa bộ lọc".contentEquals(text(n))));

        selectPriceFilter();
        var clearWhileSearchFocused=awaitNode(n->"Xóa bộ lọc".contentEquals(text(n)));
        automation.waitForIdle(350,5000);
        focus(awaitNode(this::isSearchField));
        awaitNode(n->isSearchField(n)&&n.isAccessibilityFocused());
        click(clearWhileSearchFocused);
        awaitNode(n->isSearchField(n)&&n.isAccessibilityFocused());
        assertNull(find(automation.getRootInActiveWindow(),n->"Xóa bộ lọc".contentEquals(text(n))));
    }

    private void selectPriceFilter(){
        click(awaitNode(n->"Giá thuê mỗi ngày".contentEquals(description(n))));
        click(awaitNode(n->"Trên 5.000.000 VND".contentEquals(text(n))));
    }

    private boolean isSearchField(AccessibilityNodeInfo node){
        return node.isEditable()&&"Tìm sản phẩm".contentEquals(node.getHintText()==null?"":node.getHintText());
    }

    private void focus(AccessibilityNodeInfo node){
        assertTrue("Could not focus "+text(node),node.isAccessibilityFocused()
                ||node.performAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS));
    }

    private void click(AccessibilityNodeInfo node){
        assertTrue("Could not activate "+text(node)+" "+description(node),node.performAction(AccessibilityNodeInfo.ACTION_CLICK));
    }

    private AccessibilityNodeInfo awaitNode(Predicate<AccessibilityNodeInfo> predicate){
        for(int attempt=0;attempt<35;attempt++){
            var node=find(automation.getRootInActiveWindow(),predicate);
            if(node!=null)return node;
            SystemClock.sleep(150);
        }
        var focused=automation.findFocus(AccessibilityNodeInfo.FOCUS_ACCESSIBILITY);
        throw new AssertionError("Expected accessibility node did not appear. Focused node: "
                +(focused==null?"none":text(focused)+" "+description(focused)));
    }

    private AccessibilityNodeInfo find(AccessibilityNodeInfo node,Predicate<AccessibilityNodeInfo> predicate){
        if(node==null)return null;
        if(node.isVisibleToUser()&&predicate.test(node))return node;
        for(int i=0;i<node.getChildCount();i++){
            var child=find(node.getChild(i),predicate);
            if(child!=null)return child;
        }
        return null;
    }

    private CharSequence text(AccessibilityNodeInfo node){return node.getText()==null?"":node.getText();}
    private CharSequence description(AccessibilityNodeInfo node){
        return node.getContentDescription()==null?"":node.getContentDescription();
    }
}
