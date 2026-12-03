package com.example.shareboxapp;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.drawable.RippleDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.InsetDrawable;
import android.os.Bundle;
import android.os.SystemClock;
import android.text.method.PasswordTransformationMethod;
import android.view.View;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.core.graphics.ColorUtils;
import androidx.navigation.fragment.NavHostFragment;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.rules.ActivityScenarioRule;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.espresso.NoMatchingViewException;
import org.junit.Before;
import com.example.shareboxapp.ui.SupabaseSessionViewModel;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.Rule;
import org.junit.rules.TestName;
import org.junit.Test;
import org.junit.runner.RunWith;
import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.action.ViewActions.closeSoftKeyboard;
import static androidx.test.espresso.action.ViewActions.replaceText;
import static androidx.test.espresso.action.ViewActions.scrollTo;
import static androidx.test.espresso.action.ViewActions.swipeUp;
import static androidx.test.espresso.Espresso.pressBack;
import static androidx.test.espresso.Espresso.pressBackUnconditionally;
import static androidx.test.espresso.assertion.ViewAssertions.doesNotExist;
import static androidx.test.espresso.assertion.ViewAssertions.matches;
import static androidx.test.espresso.matcher.ViewMatchers.hasSibling;
import static androidx.test.espresso.matcher.ViewMatchers.isClickable;
import static androidx.test.espresso.matcher.ViewMatchers.isDescendantOfA;
import static androidx.test.espresso.matcher.ViewMatchers.isCompletelyDisplayed;
import static androidx.test.espresso.matcher.ViewMatchers.isSelected;
import static androidx.test.espresso.matcher.ViewMatchers.withId;
import static androidx.test.espresso.matcher.ViewMatchers.withParent;
import static androidx.test.espresso.matcher.ViewMatchers.isDisplayed;
import static androidx.test.espresso.matcher.ViewMatchers.withText;
import static androidx.test.espresso.matcher.ViewMatchers.withHint;
import static androidx.test.espresso.matcher.ViewMatchers.withContentDescription;
import static org.hamcrest.CoreMatchers.allOf;
import static org.hamcrest.CoreMatchers.not;
import static org.hamcrest.CoreMatchers.startsWith;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assume.assumeTrue;
import static com.example.shareboxapp.data.Models.*;

@RunWith(AndroidJUnit4.class)
public final class ShareBoxInstrumentedTest {
    @Rule public final ActivityScenarioRule<MainActivity> activity=new ActivityScenarioRule<>(MainActivity.class);

    @Rule public final TestName testName=new TestName();

    @Before public void requireExpectedSupabaseSession(){
        String method=testName.getMethodName();
        boolean signedOut="splashOpensLoginWithoutAStartupBackStack".equals(method)
                ||"registrationTogglesPasswordIconAndMask".equals(method)
                ||"missingGoogleTokenKeepsLoginOpen".equals(method);
        requireSession(activity.getScenario(),!signedOut);
    }

    static void requireSession(ActivityScenario<MainActivity> scenario,boolean signedIn){
        var expected=signedIn?SupabaseSessionViewModel.Stage.READY:SupabaseSessionViewModel.Stage.SIGNED_OUT;
        var current=new AtomicReference<SupabaseSessionViewModel.State>();
        long deadline=SystemClock.uptimeMillis()+30000;
        do{
            scenario.onActivity(a->current.set(a.authSession().current()));
            var state=current.get();
            if(!state.busy){
                assumeTrue(signedIn?"Sign in with a verified Supabase test account first":"Use a signed-out test device",
                        state.stage==expected);
                return;
            }
            SystemClock.sleep(100);
        }while(SystemClock.uptimeMillis()<deadline);
        throw new AssertionError("Supabase session did not settle before the UI test");
    }

    @Test public void authenticationAndFeatureDestinations() {
        shown("Sản phẩm nổi bật");
        tap("Khám phá");
        onView(withText("7 kết quả")).check(doesNotExist());
        tap("Tin nhắn");
        shown("Chat");
        tap("Cá nhân");
        shown("Sản phẩm của tôi");
        tap("Sản phẩm của tôi");
        shown("Tất cả 6");
        onView(allOf(withContentDescription("Quay lại"),isDisplayed())).perform(click());
        shown("Cài đặt");

        int[] routes={R.id.product,R.id.chat,R.id.ai_chat,R.id.tx_request,R.id.transactions,R.id.tx_detail,
                R.id.payment,R.id.finance,R.id.notifications,R.id.wishlist,R.id.edit_profile,R.id.my_products,
                R.id.create_product,R.id.settings,R.id.states};
        String[] headers={"Máy ảnh Canon EOS 200D kèm lens 18-55mm","Trần Quốc Lâm","ShareBox AI",
                "Yêu cầu thuê / mượn","Giao dịch của tôi","Chi tiết giao dịch","Số tiền cần thanh toán","Tài chính",
                "Thông báo","Yêu thích","Chỉnh sửa hồ sơ","Sản phẩm của tôi","Đăng tin mới","Cài đặt & hỗ trợ","Không thể kết nối"};
        for(int i=0;i<routes.length;i++){
            final int route=routes[i];
            activity.getScenario().onActivity(a->{
                Bundle args=new Bundle();
                args.putInt("id",route==R.id.product||route==R.id.chat||route==R.id.tx_request||
                        route==R.id.tx_detail||route==R.id.payment?1:0);
                a.open(route,args);
            });
            shown(headers[i]);
            activity.getScenario().onActivity(a->a.back());
        }
    }

    @Test public void requestSubmissionReusesChatAndListsPending() {
        activity.getScenario().onActivity(a->{
            a.reset(R.id.home);
            Bundle args=new Bundle();
            args.putInt("id",1);
            a.open(R.id.tx_request,args);
        });
        shown("Yêu cầu thuê / mượn");
        tap("Gửi yêu cầu");
        shown("Xem giao dịch của tôi");
        activity.getScenario().onActivity(a->{
            assertEquals(5,a.model.state.chats.size());
            Transaction created=a.model.state.transactions.get(0);
            assertEquals(1,created.productId);
            assertEquals(Stage.PENDING,created.stage());
            assertNotNull(a.model.state.chats.get(1).latest());
        });
        tap("Xem giao dịch của tôi");
        shown("Giao dịch của tôi");
    }

    @Test public void searchFinanceThemeAndRoleConfirmations() throws InterruptedException {
        activity.getScenario().onActivity(a->{
            a.reset(R.id.home);
        });
        tap("Khám phá");
        onView(withHint(R.string.sb_product_search_hint)).perform(replaceText("may anh"),closeSoftKeyboard());
        onView(withText("1 kết quả")).check(doesNotExist());
        // The outgoing grid can still contain this listing while RecyclerView animates the new results.
        var settled=new java.util.concurrent.CountDownLatch(1);
        activity.getScenario().onActivity(a->{
            var results=(androidx.recyclerview.widget.RecyclerView)a.findViewById(R.id.items);
            var animator=results.getItemAnimator();
            if(animator==null)settled.countDown();
            else animator.isRunning(settled::countDown);
        });
        assertTrue("Search results animation did not settle",settled.await(5,java.util.concurrent.TimeUnit.SECONDS));
        tap("Máy ảnh Canon EOS 200D");
        shown("Máy ảnh Canon EOS 200D kèm lens 18-55mm");
        pressBack();
        tap("Cá nhân");
        tap("Tài chính");
        shown("4.820.000đ");
        tap("Quý này");
        pressBack();
        tap("Cài đặt");
        onView(withContentDescription("Chế độ tối")).perform(click());
        shown("Cài đặt & hỗ trợ");
        activity.getScenario().onActivity(a->org.junit.Assert.assertTrue(a.model.state.dark));
        onView(withContentDescription("Chế độ tối")).perform(click());
        shown("Cài đặt & hỗ trợ");

        activity.getScenario().onActivity(a->{
            Bundle b=new Bundle();
            b.putInt("id",1);
            a.open(R.id.tx_detail,b);
        });
        confirm("Mô phỏng chủ đồ: Duyệt yêu cầu");
        tap("Xem thanh toán & đặt cọc");
        tap("Tiền mặt");
        confirm("Tôi đã thanh toán");
        stage(Stage.PAYMENT);
        confirm("Mô phỏng chủ đồ: Xác nhận đã nhận tiền");
        stage(Stage.HANDOVER);
        tap("Về chi tiết giao dịch");
        confirm("Tôi đã nhận đồ");
        stage(Stage.HANDOVER);
        confirm("Mô phỏng chủ đồ: Xác nhận đã giao đồ");
        stage(Stage.ACTIVE);
        confirm("Xác nhận đã trả đồ");
        stage(Stage.RETURN);
        tap("Mô phỏng chủ đồ: Xác nhận đã nhận lại");
        onView(withHint("0")).perform(replaceText("150000"));
        tap("Xác nhận");
        stage(Stage.COMPLETE);
        activity.getScenario().onActivity(a->assertEquals(850000L,a.model.state.transaction(1).refund()));
    }

    @Test public void splashOpensLoginWithoutAStartupBackStack() {
        onView(withText("Chạm để tiếp tục")).check(doesNotExist());
        shown("Chào mừng trở lại");
        shown("Đăng nhập");
        onView(withText(R.string.sb_auth_google_continue)).perform(scrollTo()).check(matches(isDisplayed()));
        onView(withText("Khám phá đồ dùng")).check(doesNotExist());
        activity.getScenario().onActivity(a->{
            var host=(NavHostFragment)a.getSupportFragmentManager().findFragmentById(R.id.nav_host);
            assertNotNull(host);
            var nav=host.getNavController();
            assertEquals(R.id.auth,nav.getCurrentDestination().getId());
            assertNull(nav.getPreviousBackStackEntry());
            assertFalse(a.model.state.signedIn);
        });
        pressBackUnconditionally();
    }

    @Test public void missingGoogleTokenKeepsLoginOpen() throws InterruptedException {
        var finished=new java.util.concurrent.CountDownLatch(1);
        activity.getScenario().onActivity(a->{
            var auth=a.authSession();
            auth.signInWithGoogleIdToken("","");
            auth.observe().observe(a,session->{
                if(!session.busy)finished.countDown();
            });
        });
        assertTrue("Google sign-in did not finish",finished.await(10,java.util.concurrent.TimeUnit.SECONDS));
        activity.getScenario().onActivity(a->{
            var session=a.authSession().current();
            assertEquals(SupabaseSessionViewModel.Stage.SIGNED_OUT,session.stage);
            assertEquals(R.string.sb_auth_google_token_rejected,session.message);
            assertTrue(session.failure);
            assertNull(session.account);
            var nav=(NavHostFragment)a.getSupportFragmentManager().findFragmentById(R.id.nav_host);
            assertNotNull(nav);
            assertEquals(R.id.auth,nav.getNavController().getCurrentDestination().getId());
        });
        onView(withText(R.string.sb_auth_google_token_rejected)).perform(scrollTo()).check(matches(isDisplayed()));
    }

    @Test public void registrationTogglesPasswordIconAndMask() {
        activity.getScenario().onActivity(a->a.reset(R.id.auth));
        tap("Chưa có tài khoản? Đăng ký");
        onView(withText("Đã có tài khoản? Đăng nhập")).perform(scrollTo()).check(matches(isDisplayed()));
        var firstField=allOf(withId(R.id.password_visibility),
                withParent(withParent(androidx.test.espresso.matcher.ViewMatchers.hasDescendant(withText("Mật khẩu")))));
        var eye=onView(firstField).perform(scrollTo());
        Bitmap[] icons=new Bitmap[2];
        eye.check((view,error)->{
            if(error!=null)throw error;
            icons[0]=iconImage((ImageButton)view);
            assertTrue(passwordInput((ImageButton)view).getTransformationMethod() instanceof PasswordTransformationMethod);
        });
        eye.perform(click()).check((view,error)->{
            if(error!=null)throw error;
            icons[1]=iconImage((ImageButton)view);
            assertFalse(passwordInput((ImageButton)view).getTransformationMethod() instanceof PasswordTransformationMethod);
            assertEquals("Ẩn mật khẩu",view.getContentDescription());
            assertFalse(icons[0].sameAs(icons[1]));
        });
        eye.perform(click()).check((view,error)->{
            if(error!=null)throw error;
            assertTrue(passwordInput((ImageButton)view).getTransformationMethod() instanceof PasswordTransformationMethod);
            assertEquals("Hiện mật khẩu",view.getContentDescription());
            assertTrue(icons[0].sameAs(iconImage((ImageButton)view)));
        });
    }

    @Test public void exploreSearchAndFavoriteReflectCurrentState() {
        startAtHome();
        tap("Khám phá");
        var search=onView(withHint(R.string.sb_product_search_hint));
        int[] width={0};
        search.check(matches(isCompletelyDisplayed())).check((view,error)->width[0]=view.getWidth());
        tap("Điện tử");
        search.perform(replaceText("may anh"));
        shown("1 kết quả");
        search.check((view,error)->assertEquals(width[0],view.getWidth()));
        var heart=onView(allOf(withId(R.id.favorite),isDisplayed()));
        Bitmap[] outlined={null};
        heart.check(matches(isSelected())).perform(click()).check(matches(not(isSelected())));
        heart.check((view,error)->outlined[0]=iconImage((ImageButton)view));
        activity.getScenario().onActivity(a->assertFalse(a.model.state.favorites.contains(1)));
        heart.perform(click()).check(matches(isSelected())).check((view,error)->
                assertFalse(outlined[0].sameAs(iconImage((ImageButton)view))));
        activity.getScenario().onActivity(a->assertTrue(a.model.state.favorites.contains(1)));
        heart.perform(click()).check(matches(not(isSelected()))).check((view,error)->
                assertTrue(outlined[0].sameAs(iconImage((ImageButton)view))));
        onView(withContentDescription("Xóa tìm kiếm")).perform(click());
        shown("3 kết quả");
        search.check((view,error)->assertEquals(width[0],view.getWidth()));
        onView(withContentDescription("Giá thuê mỗi ngày")).perform(click());
        tap("500.000 – dưới 1.000.000 VND");
        shown("0 kết quả");
        onView(withText("Điện tử")).check(matches(isSelected()));
        onView(allOf(withText("Miễn phí"),isClickable())).perform(click());
        shown("0 kết quả");
        tap("Xóa bộ lọc");
        onView(withText("7 kết quả")).check(doesNotExist());
        onView(withText("Tất cả")).check(matches(isSelected()));
    }

    @Test public void homeControlsAndProfileAboutOpenTheirOwnContent() {
        startAtHome();
        onView(withContentDescription("ShareBox AI")).check(doesNotExist());
        onView(withContentDescription("Chế độ tối")).perform(click());
        onView(withContentDescription("Chế độ sáng")).check(matches(isDisplayed())).perform(click());
        onView(withContentDescription("Chế độ tối")).check(matches(isDisplayed()));
        onView(withContentDescription("Thông báo")).perform(click());
        shown("Thông báo");
        pressBack();
        onView(withContentDescription(R.string.sb_home_finance)).perform(click());
        shown("Tài chính");
        pressBack();
        tap("Cá nhân");
        onView(withText("Về ShareBox")).perform(scrollTo(),click());
        shown("ShareBox 1.0.0\nChia sẻ tiện ích – Kết nối cộng đồng.");
        tap("Đóng");
        shown("Cài đặt");
        onView(withText("Cài đặt & hỗ trợ")).check(doesNotExist());
    }

    private void startAtHome(){
        activity.getScenario().onActivity(a->{
            a.reset(R.id.home);
        });
    }

    @Test public void bottomTabsAndInboxUnreadWorkInBothThemes() {
        startAtHome();
        verifyTabsAndInbox();
        tap("Trang chủ");
        onView(withContentDescription("Chế độ tối")).perform(click());
        onView(withContentDescription("Chế độ sáng")).check(matches(isDisplayed()));
        verifyTabsAndInbox();
        tap("Trang chủ");
        onView(withContentDescription("Chế độ sáng")).perform(click());
        onView(withContentDescription("Chế độ tối")).check(matches(isDisplayed()));
    }

    @Test public void transactionLabelsAndAllFilterRemainUsable(){
        startAtHome();
        for(boolean dark:new boolean[]{false,true}){
            activity.getScenario().onActivity(a->{a.reset(R.id.home);a.dark(dark);a.open(R.id.transactions,null);});
            verifyTransactionFilters();
        }
        activity.getScenario().onActivity(a->a.dark(false));
    }

    private void verifyTransactionFilters(){
        shown("Giao dịch của tôi");
        onView(allOf(withText("Bạn thuê"),hasSibling(withText("Chờ xác nhận")),isDisplayed()))
                .check((view,error)->{
                    if(error!=null)throw error;
                    assertNull(view.getBackground());
                    assertNull(((LinearLayout)view.getParent()).getChildAt(1).getBackground());
                });
        String[] labels={"Tất cả 8","Chờ xác nhận 2","Đang diễn ra 4","Hoàn tất 2","Đã hủy 0"};
        onView(allOf(withText(labels[0]),isClickable()))
                .check(matches(isSelected())).check((view,error)->{
                    if(error!=null)throw error;
                    LinearLayout row=(LinearLayout)view.getParent();
                    View track=(View)row.getParent();
                    assertTrue(track instanceof android.widget.HorizontalScrollView);
                    assertNull(track.getBackground());
                    assertEquals(0,row.getPaddingStart());
                    assertEquals(0,row.getPaddingEnd());
                    assertEquals(labels.length,row.getChildCount());
                    float density=view.getResources().getDisplayMetrics().density;
                    for(int i=0;i<labels.length;i++){
                        TextView option=(TextView)row.getChildAt(i);
                        assertEquals(labels[i],option.getText().toString());
                        assertTextFits(option);
                        var fill=(GradientDrawable)((RippleDrawable)option.getBackground()).getDrawable(0);
                        assertEquals(view.getContext().getColor(i==0?R.color.sb_blue:R.color.sb_paper),
                                fill.getColor().getDefaultColor());
                        assertEquals(Math.round(28*density),fill.getCornerRadius(),0);
                        assertEquals(i==0,option.isSelected());
                        assertEquals(Math.round(13*density),option.getPaddingStart());
                        if(i>0)assertEquals(Math.round(8*density),option.getLeft()-row.getChildAt(i-1).getRight());
                    }
                });
        int[][] expected={{1,2,3,4,5,6,7,8},{1,2},{3,4,5,6},{7,8},{}};
        verifyTransactionRows(expected[0]);
        for(int i:new int[]{1,2,3,4,0}){
            onView(allOf(withText(labels[i]),isClickable())).perform(scrollTo(),click())
                    .check(matches(allOf(isSelected(),isCompletelyDisplayed())))
                    .check((view,error)->{
                        if(error!=null)throw error;
                        var fill=(GradientDrawable)((RippleDrawable)view.getBackground()).getDrawable(0);
                        assertEquals(view.getContext().getColor(R.color.sb_blue),fill.getColor().getDefaultColor());
                    });
            verifyTransactionRows(expected[i]);
        }
    }

    private void verifyTransactionRows(int[] expected){
        if(expected.length==0){
            shown("Chưa có giao dịch");
            onView(withId(R.id.items)).check(matches(not(isDisplayed())));
            return;
        }
        var items=onView(withId(R.id.items));
        items.check((view,error)->{
            if(error!=null)throw error;
            assertEquals(expected.length,((androidx.recyclerview.widget.RecyclerView)view).getAdapter().getItemCount());
        });
        for(int i=0;i<expected.length;i++){
            int position=i;
            String[] expectedText=new String[2];
            activity.getScenario().onActivity(a->{
                Transaction transaction=a.model.state.transaction(expected[position]);
                expectedText[0]=a.model.state.product(transaction.productId).name;
                expectedText[1]=transaction.label();
                ((androidx.recyclerview.widget.RecyclerView)a.findViewById(R.id.items)).scrollToPosition(position);
            });
            items.check((view,error)->{
                if(error!=null)throw error;
                var holder=((androidx.recyclerview.widget.RecyclerView)view).findViewHolderForAdapterPosition(position);
                assertNotNull(holder);
                LinearLayout card=(LinearLayout)((android.widget.FrameLayout)holder.itemView).getChildAt(0);
                TextView status=(TextView)((LinearLayout)card.getChildAt(0)).getChildAt(1);
                LinearLayout product=(LinearLayout)((LinearLayout)card.getChildAt(1)).getChildAt(1);
                assertEquals(expectedText[0],((TextView)product.getChildAt(0)).getText().toString());
                assertEquals(expectedText[1],status.getText().toString());
            });
        }
    }

    @Test public void listingDraftIsDiscardedWhenSwitchingTabs(){
        startAtHome();
        tap("Tin nhắn");
        var plus=onView(withId(R.id.nav_create));
        plus.perform(click());
        verifySelectedTab(R.id.nav_create);
        shown("Đăng tin mới");
        pressBack();
        shown("Chat");
        verifySelectedTab(R.id.nav_chat);

        plus.perform(click());
        var name=onView(withHint("Ví dụ: Máy ảnh Canon EOS 200D"));
        name.perform(replaceText("Bản nháp"),closeSoftKeyboard());
        pressBack();
        shown("Bỏ thay đổi chưa lưu?");
        tap("Tiếp tục chỉnh sửa");
        name.check(matches(withText("Bản nháp")));
        onView(withContentDescription("Quay lại")).perform(click());
        shown("Bỏ thay đổi chưa lưu?");
        tap("Tiếp tục chỉnh sửa");
        tap("Trang chủ");
        shown("Bỏ thay đổi chưa lưu?");
        tap("Tiếp tục chỉnh sửa");
        name.check(matches(withText("Bản nháp")));
        tap("Trang chủ");
        tap("Bỏ thay đổi");
        shown("Sản phẩm nổi bật");
        tap("Tin nhắn");
        shown("Chat");
        onView(withHint("Ví dụ: Máy ảnh Canon EOS 200D")).check(doesNotExist());
        plus.perform(click());
        name.check(matches(withText("")));
        verifySelectedTab(R.id.nav_create);
        onView(withText("Như mới")).check(doesNotExist());
        name.perform(replaceText("Máy thử điều kiện"));
        int[] conditionSize=new int[2];
        onView(allOf(withText("Mới"),isClickable())).perform(scrollTo()).check(matches(isSelected())).check((view,error)->{
            if(error!=null)throw error;
            conditionSize[0]=view.getWidth();
            conditionSize[1]=view.getHeight();
        });
        onView(allOf(withText("Đã dùng"),isClickable())).perform(scrollTo()).check((view,error)->{
            if(error!=null)throw error;
            assertEquals(conditionSize[0],view.getWidth());
            assertEquals(conditionSize[1],view.getHeight());
        }).perform(click()).check(matches(isSelected()));
        activity.getScenario().onActivity(a->{
            var root=a.findViewById(R.id.content);
            var controls=new java.util.ArrayList<View>();
            root.findViewsWithText(controls,"Cho mượn miễn phí",View.FIND_VIEWS_WITH_TEXT);
            assertEquals(1,controls.size());
            controls.get(0).performClick();
        });
        onView(allOf(withText("Đăng tin"),withParent(withId(R.id.footer)))).perform(click());
        shown("Đăng tin thành công! Tin của bạn đang hiển thị trong Khám phá.");
        activity.getScenario().onActivity(a->assertEquals("Đã dùng",a.model.state.products.get(0).condition));
    }

    @Test public void homeBannerAndBottomTabsFitInBothThemes(){
        startAtHome();
        verifyHomeBannerAndTabs();
        onView(withContentDescription("Chế độ tối")).perform(click());
        verifyHomeBannerAndTabs();
        onView(withText(R.string.sb_home_hero_action)).perform(click());
        verifySelectedTab(R.id.nav_explore);
        verifyProductSearchHintFits();
        tap("Trang chủ");
        onView(withContentDescription("Chế độ sáng")).perform(click());
    }

    @Test public void bottomNavIndicatorTracksDestinationAndRapidSwitches() throws InterruptedException {
        startAtHome();
        for(boolean dark:new boolean[]{false,true}){
            activity.getScenario().onActivity(a->{a.reset(R.id.home);a.dark(dark);});
            shown("Sản phẩm nổi bật");
            var finished=new java.util.concurrent.CountDownLatch(1);
            boolean[] sawIntermediate={false};
            activity.getScenario().onActivity(a->{
                View bar=a.findViewById(R.id.bottom_nav);
                View home=a.findViewById(R.id.nav_home);
                View explore=a.findViewById(R.id.nav_explore);
                int start=indicatorStart(bar);
                assertTrue(start>=home.getLeft()&&start<home.getRight());
                int target=start+explore.getLeft()-home.getLeft();
                long deadline=android.os.SystemClock.uptimeMillis()+1800;
                assertTrue(explore.performClick());
                bar.postOnAnimation(new Runnable(){
                    @Override public void run(){
                        int position=indicatorStart(bar);
                        if(position>start&&position<target)sawIntermediate[0]=true;
                        if(position==target||android.os.SystemClock.uptimeMillis()>=deadline)finished.countDown();
                        else bar.postOnAnimation(this);
                    }
                });
            });
            assertTrue(finished.await(3,java.util.concurrent.TimeUnit.SECONDS));
            activity.getScenario().onActivity(a->{
                if(android.animation.ValueAnimator.areAnimatorsEnabled())assertTrue(sawIntermediate[0]);
                View bar=a.findViewById(R.id.bottom_nav);
                View explore=a.findViewById(R.id.nav_explore);
                int position=indicatorStart(bar);
                assertTrue(position>=explore.getLeft()&&position<explore.getRight());
                assertTrue(a.findViewById(R.id.nav_home).performClick());
                assertTrue(a.findViewById(R.id.nav_chat).performClick());
                assertTrue(a.findViewById(R.id.nav_profile).performClick());
                var host=(NavHostFragment)a.getSupportFragmentManager().findFragmentById(R.id.nav_host);
                assertEquals(R.id.profile,host.getNavController().getCurrentDestination().getId());
            });
            verifySelectedTab(R.id.nav_profile);
            shown("Sản phẩm của tôi");
            long deadline=android.os.SystemClock.uptimeMillis()+2000;
            boolean[] settled={false};
            do{
                activity.getScenario().onActivity(a->{
                    View profile=a.findViewById(R.id.nav_profile);
                    int start=indicatorStart(a.findViewById(R.id.bottom_nav));
                    settled[0]=start>=profile.getLeft()&&start<profile.getRight();
                });
                if(!settled[0])android.os.SystemClock.sleep(20);
            }while(!settled[0]&&android.os.SystemClock.uptimeMillis()<deadline);
            assertTrue(settled[0]);
        }
        activity.getScenario().onActivity(a->a.dark(false));
    }

    private int indicatorStart(View bar){
        Bitmap bitmap=Bitmap.createBitmap(bar.getWidth(),1,Bitmap.Config.ARGB_8888);
        try{
            Canvas canvas=new Canvas(bitmap);
            canvas.translate(0,-bar.getHeight()/2);
            bar.draw(canvas);
            int tint=bar.getContext().getColor(R.color.sb_tint);
            for(int x=0;x<bitmap.getWidth();x++)if(bitmap.getPixel(x,0)==tint)return x;
            return -1;
        }finally{
            bitmap.recycle();
        }
    }

    @Test public void listingAddImageHasCenteredVectorAndDeliversPickerResult() throws android.content.IntentFilter.MalformedMimeTypeException {
        startAtHome();
        var instrumentation=androidx.test.platform.app.InstrumentationRegistry.getInstrumentation();
        var filter=new android.content.IntentFilter(android.content.Intent.ACTION_GET_CONTENT);
        filter.addCategory(android.content.Intent.CATEGORY_OPENABLE);
        filter.addDataType("image/*");
        var uri=android.net.Uri.parse("android.resource://com.example.shareboxapp/"+R.drawable.welcome_art);
        var result=new android.app.Instrumentation.ActivityResult(android.app.Activity.RESULT_OK,new android.content.Intent().setData(uri));
        var monitor=instrumentation.addMonitor(filter,result,true);
        try{
            for(boolean dark:new boolean[]{false,true}){
                activity.getScenario().onActivity(a->{a.reset(R.id.home);a.dark(dark);});
                onView(withId(R.id.nav_create)).perform(click());
                onView(withContentDescription(R.string.sb_add_listing_image))
                        .check(matches(isCompletelyDisplayed())).check((view,error)->{
                            if(error!=null)throw error;
                            var button=(LinearLayout)view;
                            var icon=(android.widget.ImageView)button.getChildAt(0);
                            float density=view.getResources().getDisplayMetrics().density;
                            assertEquals(Math.round(85*density),button.getWidth());
                            assertEquals(Math.round(82*density),button.getHeight());
                            assertEquals(Math.round(24*density),icon.getWidth());
                            assertEquals(icon.getWidth(),icon.getHeight());
                            assertTrue(Math.abs(icon.getLeft()+icon.getRight()-button.getWidth())<=1);
                            assertNotNull(icon.getDrawable());
                            assertNotNull(icon.getImageTintList());
                            assertEquals(view.getContext().getColor(R.color.sb_ink),icon.getImageTintList().getDefaultColor());
                        }).perform(click());
                onView(withContentDescription("Ảnh bìa")).check(matches(isDisplayed()));
            }
            assertEquals(2,monitor.getHits());
        }finally{
            instrumentation.removeMonitor(monitor);
            activity.getScenario().onActivity(a->a.dark(false));
        }
    }

    private void verifyHomeBannerAndTabs(){
        verifyProductSearchHintFits();
        onView(withContentDescription(R.string.sb_home_finance)).check(matches(isCompletelyDisplayed())).check((view,error)->{
            if(error!=null)throw error;
            assertTextFits((TextView)view);
        });
        onView(withId(R.id.hero_title)).check(matches(isCompletelyDisplayed())).check((view,error)->{
            if(error!=null)throw error;
            assertTextFits((TextView)view);
            View words=(View)view.getParent();
            View art=((View)words.getParent()).findViewById(R.id.hero_art);
            assertTrue(words.getRight()<=art.getLeft()||art.getRight()<=words.getLeft());
        });
        onView(withText(R.string.sb_home_hero_action)).check(matches(isCompletelyDisplayed()))
                .check((view,error)->{
                    if(error!=null)throw error;
                    assertTextFits((TextView)view);
                });
        onView(withId(R.id.nav_create)).check(matches(isCompletelyDisplayed())).check((view,error)->{
            if(error!=null)throw error;
            View bar=(View)view.getParent();
            assertTrue(view instanceof ImageButton);
            assertNotNull(((ImageButton)view).getDrawable());
            assertEquals("Đăng tin mới",view.getContentDescription());
            assertTrue(Math.abs(view.getLeft()+view.getRight()-bar.getWidth())<=1);
            assertTrue(Math.abs(view.getTop()+view.getBottom()-bar.getHeight())<=1);
        });
        for(int tab:new int[]{R.id.nav_home,R.id.nav_explore,R.id.nav_chat,R.id.nav_profile}){
            onView(withId(tab)).check(matches(isCompletelyDisplayed())).check((view,error)->{
                if(error!=null)throw error;
                assertTextFits((TextView)view);
            });
        }
    }

    private void verifyProductSearchHintFits(){
        onView(withHint(R.string.sb_product_search_hint)).check(matches(isCompletelyDisplayed())).check((view,error)->{
            if(error!=null)throw error;
            TextView input=(TextView)view;
            assertTrue(input.getPaint().measureText(input.getHint().toString())<=
                    input.getWidth()-input.getCompoundPaddingLeft()-input.getCompoundPaddingRight());
        });
    }

    private void assertTextFits(TextView text){
        assertNotNull(text.getLayout());
        assertTrue(text.getText().toString(),text.getLayout().getHeight()<=
                text.getHeight()-text.getCompoundPaddingTop()-text.getCompoundPaddingBottom());
        for(int line=0;line<text.getLineCount();line++)assertEquals(0,text.getLayout().getEllipsisCount(line));
        assertEquals(text.length(),text.getLayout().getLineEnd(text.getLineCount()-1));
    }

    @Test public void sharedFieldLabelsAndChatComposerRemainUsable(){
        activity.getScenario().onActivity(a->a.reset(R.id.auth));
        onView(withId(R.id.field_title)).check((view,error)->{
            if(error!=null)throw error;
            assertEquals(R.id.field_input,view.getLabelFor());
        });
        onView(withId(R.id.password_label)).check((view,error)->{
            if(error!=null)throw error;
            assertEquals(R.id.password_input,view.getLabelFor());
        });

        startAtHome();
        activity.getScenario().onActivity(a->{
            Bundle args=new Bundle();
            args.putInt("id",1);
            a.open(R.id.chat,args);
        });
        onView(withId(R.id.pick_image)).check(matches(isCompletelyDisplayed()));
        onView(withId(R.id.pick_qr)).check(matches(isCompletelyDisplayed()));
        String message="Lịch thuê cuối tuần còn trống không?";
        onView(withId(R.id.message_input)).perform(replaceText(message));
        onView(withId(R.id.send_message)).perform(click());
        activity.getScenario().onActivity(a->assertEquals(message,a.model.state.chats.get(1).latest().text));

        activity.getScenario().onActivity(a->a.open(R.id.ai_chat,null));
        onView(withHint(R.string.sb_assistant_message_hint)).check(matches(isCompletelyDisplayed()));
        onView(withId(R.id.pick_image)).check(matches(not(isDisplayed())));
        onView(withId(R.id.pick_qr)).check(matches(not(isDisplayed())));
        onView(withId(R.id.send_message)).check(matches(isCompletelyDisplayed()));
    }

    @Test public void homeAiShortcutIsOptInAndOpensTheAssistant(){
        activity.getScenario().onActivity(a->a.setHomeAiShortcut(false));
        try{
            startAtHome();
            onView(withText("Mở ShareBox AI")).check(doesNotExist());
            tap("Cá nhân");
            tap("Cài đặt");
            onView(withContentDescription("Lối tắt ShareBox AI")).perform(click());
            tap("Trang chủ");
            tap("Mở ShareBox AI");
            shown("ShareBox AI");
        }finally{
            activity.getScenario().onActivity(a->a.setHomeAiShortcut(false));
        }
    }

    @Test public void listingValidationRevealsTheFirstOffscreenError(){
        startAtHome();
        onView(withId(R.id.nav_create)).perform(click());
        onView(withHint("Ví dụ: Máy ảnh Canon EOS 200D")).perform(replaceText("Tên hợp lệ"),closeSoftKeyboard());
        onView(allOf(withText("Đăng tin"),withParent(withId(R.id.footer)))).perform(click());
        shown("Nhập giá thuê mỗi ngày");
        onView(withHint("250000")).check(matches(isDisplayed())).check((view,error)->{
            if(error!=null)throw error;
            assertTrue(view.hasFocus());
        });
    }

    @Test public void auditFixesWorkInLightAndDarkThemes(){
        startAtHome();
        verifyAuditFixes();
        onView(withContentDescription("Chế độ tối")).perform(click());
        onView(withContentDescription("Chế độ sáng")).check(matches(isDisplayed()));
        verifyAuditFixes();
        onView(withContentDescription("Chế độ sáng")).perform(click());
        onView(withContentDescription("Chế độ tối")).check(matches(isDisplayed()));
    }

    private void verifyAuditFixes(){
        tap("Khám phá");
        onView(withContentDescription("Mở ShareBox AI")).check(doesNotExist());
        var search=onView(withHint(R.string.sb_product_search_hint));
        search.perform(replaceText("canon"),closeSoftKeyboard());
        onView(withContentDescription("Dạng danh sách")).perform(click());
        var sort=onView(withContentDescription(startsWith("Sắp xếp · ")));
        CharSequence[] order={null};
        sort.perform(click()).check((view,error)->order[0]=view.getContentDescription());
        onView(withContentDescription("Giá thuê mỗi ngày")).perform(click());
        tap("Dưới 500.000 VND");
        shown("1 kết quả");
        onView(withContentDescription("Giá thuê mỗi ngày · Dưới 500.000 VND"))
                .check(matches(withText("Dưới 500.000 VND ▾")));
        onView(withText("Xóa bộ lọc")).check(matches(isDescendantOfA(withId(R.id.above))));
        onView(withContentDescription("Giá thuê mỗi ngày · Dưới 500.000 VND")).perform(click());
        tap("Trên 5.000.000 VND");
        shown("0 kết quả");
        onView(withContentDescription("Tình trạng")).check(matches(isCompletelyDisplayed()));
        tap("Xóa bộ lọc");
        search.check(matches(withText("canon")));
        onView(withContentDescription("Dạng danh sách")).check(matches(isSelected()));
        sort.check((view,error)->assertEquals(order[0],view.getContentDescription()));
        shown("Máy ảnh Canon EOS 200D");

        onView(withId(R.id.nav_create)).perform(click());
        var name=onView(withHint("Ví dụ: Máy ảnh Canon EOS 200D"));
        name.perform(replaceText("Kiểm tra bản nháp"),closeSoftKeyboard());
        tap("Trang chủ");
        shown("Bỏ thay đổi chưa lưu?");
        tap("Tiếp tục chỉnh sửa");
        name.check(matches(withText("Kiểm tra bản nháp")));
        tap("Trang chủ");
        tap("Bỏ thay đổi");
        shown("Sản phẩm nổi bật");
    }

    @Test public void locationAndConditionPickersCanBeCombined(){
        startAtHome();
        tap("Khám phá");
        onView(withContentDescription("Địa điểm")).perform(click());
        tap("TP. Hồ Chí Minh");
        shown("7 kết quả");

        onView(withContentDescription("Tình trạng")).perform(click());
        onView(withText("Như mới")).check(doesNotExist());
        tap("Mới");
        shown("0 kết quả");
        onView(withContentDescription("Tình trạng · Mới")).perform(click());
        tap("Đã dùng");
        shown("7 kết quả");
        onView(withContentDescription("Địa điểm · TP. Hồ Chí Minh")).check(matches(isSelected()))
                .check(matches(withText("TP. Hồ Chí Minh ▾")));
        onView(withContentDescription("Tình trạng · Đã dùng")).check(matches(withText("Đã dùng ▾")));
        onView(withText("7 kết quả")).check(matches(isDescendantOfA(withId(R.id.above))));
        onView(withText("Xóa bộ lọc")).check(matches(isDescendantOfA(withId(R.id.above))));
        onView(withId(R.id.items)).perform(swipeUp());
        onView(withText("Xóa bộ lọc")).check(matches(isCompletelyDisplayed()));
        onView(withContentDescription("Địa điểm · TP. Hồ Chí Minh")).perform(click());
        tap("Hà Nội");
        shown("0 kết quả");
    }

    private void verifyTabsAndInbox(){
        verifySelectedTab(R.id.nav_home);
        verifyBottomTabPress();
        verifyHomeHeader();
        onView(withText("Sản phẩm nổi bật")).check((view,error)->{
            if(error!=null)throw error;
            assertTrue(androidx.core.view.ViewCompat.isAccessibilityHeading(view));
        });
        onView(allOf(withId(R.id.favorite),withContentDescription(startsWith("Bỏ Máy ảnh Canon EOS 200D"))))
                .check(matches(isDisplayed()));
        tap("Khám phá");
        verifySelectedTab(R.id.nav_explore);
        verifyExploreControls();
        var sort=onView(withContentDescription(startsWith("Sắp xếp · ")));
        CharSequence[] sortBefore={null};
        View[] sortControl={null};
        int[] sortSize=new int[2];
        sort.check(matches(isCompletelyDisplayed())).check((view,error)->{
            if(error!=null)throw error;
            sortBefore[0]=view.getContentDescription();
            sortControl[0]=view;
            sortSize[0]=view.getWidth();
            sortSize[1]=view.getHeight();
            assertTextFits((TextView)view);
        });
        for(int i=0;i<2;i++){
            sort.perform(click()).check((view,error)->{
                if(error!=null)throw error;
                assertSame(sortControl[0],view);
                assertFalse(sortBefore[0].equals(view.getContentDescription()));
                assertEquals(sortSize[0],view.getWidth());
                assertEquals(sortSize[1],view.getHeight());
                assertTextFits((TextView)view);
            });
        }
        View[] listControl={null};
        onView(withContentDescription("Dạng danh sách")).check((view,error)->{
            if(error!=null)throw error;
            listControl[0]=view;
        }).perform(click()).check(matches(isSelected())).check((view,error)->assertSame(listControl[0],view));
        tap("Tin nhắn");
        verifySelectedTab(R.id.nav_chat);
        onView(withHint("Tìm cuộc trò chuyện")).perform(replaceText("tran quoc lam"),closeSoftKeyboard());
        shown("Trần Quốc Lâm");
        var menu=onView(withContentDescription("Tùy chọn cho Trần Quốc Lâm"));
        long before=unreadForCamera();
        menu.check(matches(isCompletelyDisplayed())).check((view,error)->{
            if(error!=null)throw error;
            assertEquals(view.getWidth(),view.getHeight());
            assertEquals(view.getResources().getDimensionPixelSize(R.dimen.sb_touch_target),view.getWidth());
            var indicator=((InsetDrawable)view.getBackground()).getDrawable();
            assertTrue(indicator.getBounds().width()<view.getWidth());
            var group=(LinearLayout)view.getParent();
            View timestamp=group.getChildAt(1);
            assertTrue(Math.abs(timestamp.getTop()+timestamp.getBottom()-view.getTop()-view.getBottom())<=2);
            if(before>0){
                var badge=(TextView)group.getChildAt(group.getChildCount()-2);
                assertTrue(view.getLeft()>=badge.getRight()&&badge.getLeft()>timestamp.getRight());
                assertTrue(Math.abs(badge.getTop()+badge.getBottom()-view.getTop()-view.getBottom())<=2);
                assertEquals(view.getResources().getDimensionPixelSize(R.dimen.sb_inbox_badge),badge.getWidth());
                assertEquals(badge.getWidth(),badge.getHeight());
                assertEquals(Color.WHITE,badge.getCurrentTextColor());
                assertEquals(0xffb72a47,((GradientDrawable)badge.getBackground()).getColor().getDefaultColor());
            }
        }).perform(click());
        tap(before>0?"Đánh dấu đã đọc":"Đánh dấu chưa đọc");
        assertEquals(before>0?0:1,unreadForCamera());
        var badge=onView(withContentDescription("1 tin nhắn chưa đọc"));
        if(before>0)badge.check(doesNotExist());
        else badge.check(matches(isDisplayed()));
        shown("✧   ShareBox AI");
        tap("Cá nhân");
        verifySelectedTab(R.id.nav_profile);
    }

    private void verifyExploreControls(){
        View[] groups=new View[4];
        onView(withText("Tất cả")).check(matches(isSelected())).check((view,error)->{
            if(error!=null)throw error;
            var label=(TextView)view;
            assertEquals(0,label.getPaintFlags()&Paint.UNDERLINE_TEXT_FLAG);
            var inset=(InsetDrawable)label.getBackground();
            var fill=(GradientDrawable)view.getContext().getDrawable(R.drawable.sb_explore_filter_fill);
            assertTrue(ColorUtils.calculateContrast(label.getCurrentTextColor(),fill.getColor().getDefaultColor())>=4.5);
            groups[0]=(View)label.getParent();
            View scroll=(View)groups[0].getParent();
            View viewport=(View)scroll.getParent();
            assertTrue(viewport.getClipToOutline());
            assertEquals(0,viewport.getPaddingStart());
            Outline outline=new Outline();
            viewport.getBackground().getOutline(outline);
            assertTrue(outline.getRadius()>0);
            android.graphics.Rect bounds=new android.graphics.Rect();
            assertTrue(outline.getRect(bounds));
            assertTrue(bounds.height()<label.getHeight());
            Outline foreground=new Outline();
            viewport.getForeground().getOutline(foreground);
            android.graphics.Rect strokeBounds=new android.graphics.Rect();
            assertTrue(foreground.getRect(strokeBounds));
            assertTrue(Math.abs(bounds.top-strokeBounds.top)<=1);
            assertTrue(Math.abs(bounds.bottom-strokeBounds.bottom)<=1);
            var ripple=(RippleDrawable)inset.getDrawable();
            var mask=(GradientDrawable)ripple.findDrawableByLayerId(android.R.id.mask);
            assertEquals(outline.getRadius(),fill.getCornerRadius(),1f);
            assertEquals(fill.getCornerRadius(),mask.getCornerRadius(),1f);
            assertEquals(0,label.getLeft());
            assertEquals(0,groups[0].getPaddingStart());
            assertCategoryHighlight(label);
        });
        onView(allOf(withText("Miễn phí"),isClickable())).check((view,error)->{
            if(error!=null)throw error;
            assertNotNull(view.getBackground());
            assertFalse(view.getParent()==groups[0]);
            assertFilterSize((TextView)view);
        });
        for(String label:new String[]{"Giá thuê mỗi ngày","Địa điểm","Tình trạng"}){
            onView(withContentDescription(label)).check((view,error)->{
                if(error!=null)throw error;
                var inset=(InsetDrawable)view.getBackground();
                var fill=(GradientDrawable)((RippleDrawable)inset.getDrawable()).getDrawable(0).getCurrent();
                assertTrue(fill.getCornerRadius()>0);
                assertFilterSize((TextView)view);
                assertFalse(view.getParent()==groups[0]);
                assertNull(((View)view.getParent()).getBackground());
            });
        }
        onView(withContentDescription("Giá thuê mỗi ngày")).check(matches(withText("Giá ▾")));
        View[] track={null};
        onView(withContentDescription("Dạng lưới")).check((view,error)->track[0]=(View)view.getParent());
        onView(withContentDescription("Dạng danh sách")).check((view,error)->{
            assertTrue(view.getParent()==track[0]);
            assertNotNull(track[0].getBackground());
            assertEquals(0,track[0].getElevation(),0);
            assertEquals(0,view.getElevation(),0);
        });
        onView(withContentDescription(startsWith("Sắp xếp · "))).check((view,error)->{
            var sort=(TextView)view;
            assertNotNull(((RippleDrawable)sort.getBackground()).getDrawable(0).getCurrent());
            assertEquals("Mới nhất".contentEquals(sort.getText()),sort.isSelected());
        });
    }

    private void assertCategoryHighlight(View selected){
        LinearLayout options=(LinearLayout)selected.getParent();
        Bitmap bitmap=Bitmap.createBitmap(options.getWidth(),options.getHeight(),Bitmap.Config.ARGB_8888);
        try{
            options.draw(new Canvas(bitmap));
            int tint=selected.getContext().getColor(R.color.sb_tint);
            int x=selected.getLeft()+1;
            int y=(selected.getTop()+selected.getBottom())/2;
            assertEquals(tint,bitmap.getPixel(x,y));
            assertEquals(tint,bitmap.getPixel(selected.getRight()-2,y));
            int inset=selected.getResources().getDimensionPixelSize(R.dimen.sb_explore_category_inset);
            assertEquals(Color.TRANSPARENT,bitmap.getPixel(x,selected.getTop()+inset+1));
            assertEquals(Color.TRANSPARENT,bitmap.getPixel(x,selected.getBottom()-inset-2));
        }finally{
            bitmap.recycle();
        }
    }

    @Test public void categorySelectionRevealsClippedOptionsAndSettlesAfterRapidTaps(){
        startAtHome();
        for(boolean dark:new boolean[]{false,true}){
            activity.getScenario().onActivity(a->{a.reset(R.id.home);a.dark(dark);});
            tap("Khám phá");
            LinearLayout[] groups={null};
            onView(withText("Tất cả")).check((view,error)->{
                if(error!=null)throw error;
                groups[0]=(LinearLayout)view.getParent();
            });
            LinearLayout options=groups[0];
            var strip=(android.widget.HorizontalScrollView)options.getParent();
            View all=options.getChildAt(0);
            View tools=options.getChildAt(5);
            View books=options.getChildAt(7);
            int minimumClip=tools.getWidth()/3;
            View partlyVisible=tools.getRight()-strip.getWidth()>minimumClip?tools:books;

            int[] reveal={0,0};
            boolean[] movedThroughIntermediatePosition={false};
            android.view.ViewTreeObserver.OnScrollChangedListener trackReveal=()->{
                int position=strip.getScrollX();
                if(position>reveal[0]&&position<reveal[1])movedThroughIntermediatePosition[0]=true;
            };
            activity.getScenario().onActivity(a->{
                strip.scrollTo(partlyVisible.getLeft()-strip.getWidth()+partlyVisible.getWidth()/2,0);
                assertTrue(partlyVisible.getRight()>strip.getScrollX()+strip.getWidth());
                reveal[0]=strip.getScrollX();
                reveal[1]=partlyVisible.getRight()-strip.getWidth();
                strip.getViewTreeObserver().addOnScrollChangedListener(trackReveal);
                assertTrue(partlyVisible.performClick());
                assertTrue(partlyVisible.isSelected());
            });
            awaitCategoryHighlight(options,partlyVisible);
            activity.getScenario().onActivity(a->{
                strip.getViewTreeObserver().removeOnScrollChangedListener(trackReveal);
                if(android.animation.ValueAnimator.areAnimatorsEnabled())assertTrue(movedThroughIntermediatePosition[0]);
                int scroll=strip.getScrollX();
                assertTrue(partlyVisible.performClick());
                assertEquals(scroll,strip.getScrollX());
                assertTrue(tools.performClick());
            });
            awaitCategoryHighlight(options,tools);
            shown("0 kết quả");
            activity.getScenario().onActivity(a->{
                int scroll=strip.getScrollX();
                strip.scrollTo(Math.max(scroll,all.getRight()+1),0);
                assertTrue(all.getRight()<strip.getScrollX());
                assertTrue(all.performClick());
            });
            awaitCategoryHighlight(options,all);
            activity.getScenario().onActivity(a->{
                strip.scrollTo(all.getWidth()/2,0);
                assertTrue(all.getLeft()<strip.getScrollX()&&all.getRight()>strip.getScrollX());
                assertTrue(all.performClick());
            });
            awaitCategoryHighlight(options,all);

            activity.getScenario().onActivity(a->{
                assertTrue(tools.performClick());
                assertTrue(books.performClick());
                assertTrue(all.performClick());
                assertTrue(books.performClick());
            });
            awaitCategoryHighlight(options,books);
            activity.getScenario().onActivity(a->{
                for(int i=0;i<options.getChildCount();i++){
                    View option=options.getChildAt(i);
                    assertEquals(option==books,option.isSelected());
                }
            });
            tap("Xóa bộ lọc");
            onView(withText("Tất cả")).check(matches(isSelected()));
        }
        activity.getScenario().onActivity(a->a.dark(false));
    }

    private void awaitCategoryHighlight(LinearLayout options,View selected){
        var strip=(android.widget.HorizontalScrollView)options.getParent();
        AssertionError[] failure={null};
        long deadline=android.os.SystemClock.uptimeMillis()+3000;
        do{
            activity.getScenario().onActivity(a->{
                try{
                    assertTrue(selected.isSelected());
                    assertTrue(selected.getLeft()>=strip.getScrollX());
                    assertTrue(selected.getRight()<=strip.getScrollX()+strip.getWidth());
                    assertCategoryHighlight(selected);
                    failure[0]=null;
                }catch(AssertionError e){
                    failure[0]=e;
                }
            });
            if(failure[0]==null)return;
            android.os.SystemClock.sleep(20);
        }while(android.os.SystemClock.uptimeMillis()<deadline);
        throw failure[0];
    }

    private void assertFilterSize(TextView view){
        int label=(int)Math.ceil(view.getPaint().measureText(view.getText().toString()));
        int expected=Math.max(view.getMinWidth(),label+view.getPaddingStart()+view.getPaddingEnd());
        assertEquals(expected,view.getWidth());
        assertTrue(view.getHeight()>=view.getResources().getDimensionPixelSize(R.dimen.sb_touch_target));
        assertTextFits(view);
    }

    private void verifyHomeHeader(){
        onView(withContentDescription("Thông báo")).check(matches(isCompletelyDisplayed())).check((view,error)->{
            if(error!=null)throw error;
            var notifications=(android.widget.FrameLayout)view.getParent();
            var header=(LinearLayout)notifications.getParent();
            View avatar=header.getChildAt(0);
            var identity=(LinearLayout)header.getChildAt(1);
            View theme=header.getChildAt(2);
            var username=(TextView)identity.getChildAt(0);
            var financeSlot=(android.widget.FrameLayout)identity.getChildAt(1);
            var finance=(TextView)financeSlot.getChildAt(0);
            int touchTarget=view.getResources().getDimensionPixelSize(R.dimen.sb_touch_target);
            var margins=(LinearLayout.LayoutParams)header.getLayoutParams();
            assertEquals(((View)header.getParent()).getWidth(),header.getWidth());
            assertEquals(0,header.getTop());
            assertEquals(0,margins.leftMargin+margins.rightMargin+margins.topMargin);
            assertEquals(Math.max(avatar.getHeight(),identity.getHeight())+header.getPaddingTop()+header.getPaddingBottom(),header.getHeight());
            assertEquals(0,((GradientDrawable)header.getBackground()).getCornerRadius(),0);
            assertEquals(0f,finance.getTranslationY(),0);
            assertEquals(Math.round(view.getResources().getDisplayMetrics().density*5),username.getTranslationY(),0);
            assertEquals("Tài chính",finance.getContentDescription());
            assertEquals("Tài chính >",finance.getText().toString());
            var icons=finance.getCompoundDrawablesRelative();
            assertNotNull(icons[0]);
            assertEquals(Math.round(finance.getTextSize()),icons[0].getBounds().width());
            assertEquals(view.getResources().getDimensionPixelSize(R.dimen.sb_home_finance_height),financeSlot.getHeight());
            assertEquals(android.view.Gravity.CENTER,finance.getGravity());
            assertTrue(finance.getWidth()<financeSlot.getWidth());
            assertTrue(finance.getHeight()<financeSlot.getHeight());
            assertTrue(finance.isClickable());
            assertTrue(theme.getRight()<=notifications.getLeft()&&identity.getRight()<=theme.getLeft());
            assertTrue(identity.getLeft()>=avatar.getRight()&&finance.getWidth()>0);
            assertTextFits(finance);
            assertEquals(touchTarget,view.getWidth());
            assertEquals(touchTarget,avatar.getWidth());
            assertEquals("Mở hồ sơ của "+username.getText(),avatar.getContentDescription());
            assertEquals(avatar.getWidth(),avatar.getHeight());
            assertTrue(avatar.getClipToOutline());
            Outline outline=new Outline();
            avatar.getOutlineProvider().getOutline(avatar,outline);
            assertEquals(avatar.getWidth()/2f,outline.getRadius(),1f);
            float density=view.getResources().getDisplayMetrics().density;
            assertEquals(1,username.getMaxLines());
            assertEquals(android.text.TextUtils.TruncateAt.END,username.getEllipsize());
            assertEquals(30,Math.round((view.getWidth()-view.getPaddingLeft()-view.getPaddingRight())/density));
            assertEquals(30,Math.round((theme.getWidth()-theme.getPaddingLeft()-theme.getPaddingRight())/density));
            var badge=(TextView)notifications.getChildAt(1);
            int surface=((GradientDrawable)badge.getBackground()).getColor().getDefaultColor();
            assertTrue(ColorUtils.calculateContrast(badge.getCurrentTextColor(),surface)>=4.5);
        });
    }

    private void verifySelectedTab(int selected){
        activity.getScenario().onActivity(a->{
            for(int id:new int[]{R.id.nav_home,R.id.nav_explore,R.id.nav_create,R.id.nav_chat,R.id.nav_profile}){
                View tab=a.findViewById(id);
                assertEquals(id==selected,tab.isSelected());
                if(id==R.id.nav_create)assertTrue(tab.getBackground() instanceof RippleDrawable);
                else assertEquals(tab.isPressed()||tab.isFocused(),tab.getBackground().getCurrent() instanceof InsetDrawable);
            }
        });
    }

    private void verifyBottomTabPress(){
        activity.getScenario().onActivity(a->{
            View home=a.findViewById(R.id.nav_home);
            View explore=a.findViewById(R.id.nav_explore);
            int blue=a.getColor(R.color.sb_tint);
            home.setPressed(true);
            var press=(GradientDrawable)((InsetDrawable)home.getBackground().getCurrent()).getDrawable();
            int inset=a.getResources().getDimensionPixelOffset(R.dimen.sb_nav_indicator_inset);
            assertEquals(new android.graphics.Rect(inset,inset,home.getWidth()-inset,home.getHeight()-inset),press.getBounds());
            assertEquals(a.getResources().getDimensionPixelSize(R.dimen.sb_nav_indicator_corner),press.getCornerRadius(),0);
            assertTrue(ColorUtils.calculateLuminance(press.getColor().getDefaultColor())>ColorUtils.calculateLuminance(blue));
            home.setPressed(false);

            var idle=explore.getBackground().getCurrent();
            explore.setPressed(true);
            assertTrue(explore.getBackground().getCurrent() instanceof InsetDrawable);
            assertFalse(explore.isSelected());
            explore.setPressed(false);
            assertSame(idle,explore.getBackground().getCurrent());
        });
    }

    @Test public void inboxPreviewEllipsizesOnlyTheListText(){
        startAtHome();
        String message=String.join(" ",java.util.Collections.nCopies(10,"Máy ảnh còn trống cuối tuần này."));
        activity.getScenario().onActivity(a->{
            Conversation chat=a.model.state.chats.get(1);
            chat.messages.clear();
            chat.messages.add(Message.text(message,false,"09:30"));
        });
        tap("Tin nhắn");
        int[] cardHeight={0};
        onView(withContentDescription("Tùy chọn cho Trần Quốc Lâm")).check((view,error)->{
            if(error!=null)throw error;
            cardHeight[0]=inboxCard(view).getHeight();
        });
        onView(withContentDescription("Tùy chọn cho Phạm Thu Hà")).check((view,error)->{
            if(error!=null)throw error;
            assertEquals(cardHeight[0],inboxCard(view).getHeight());
        });
        onView(withText(message)).check((view,error)->{
            if(error!=null)throw error;
            var preview=(TextView)view;
            int lastLine=preview.getLineCount()-1;
            assertEquals(1,lastLine);
            assertTrue(preview.getLayout().getEllipsisCount(lastLine)>0);
        });
        tap("Trần Quốc Lâm");
        onView(withText(message)).check((view,error)->{
            if(error!=null)throw error;
            assertNull(((TextView)view).getEllipsize());
            assertEquals(message,((TextView)view).getText().toString());
        });
        activity.getScenario().onActivity(a->assertEquals(message,a.model.state.chats.get(1).latest().text));
    }

    private View inboxCard(View menu){
        View title=(View)menu.getParent();
        View words=(View)title.getParent();
        View row=(View)words.getParent();
        return (View)row.getParent();
    }

    @Test public void exploreCarouselsKeepTheirOwnPositionsAfterRecycling(){
        startAtHome();
        String[] images={"android.resource://com.example.shareboxapp/"+R.drawable.camera_art,
                "android.resource://com.example.shareboxapp/"+R.drawable.book_art,
                "android.resource://com.example.shareboxapp/"+R.drawable.drill_art};
        activity.getScenario().onActivity(a->{
            a.model.state.products.add(carouselProduct(101,"Bộ ảnh A",DEMO.plusDays(3),java.util.Arrays.asList(images)));
            a.model.state.products.add(carouselProduct(102,"Bộ ảnh B",DEMO.plusDays(2),java.util.Arrays.asList(images[1],images[2])));
            a.model.state.products.add(carouselProduct(103,"Ảnh riêng",DEMO.plusDays(1),java.util.Collections.singletonList(images[0])));
            for(int i=0;i<20;i++){
                a.model.state.products.add(carouselProduct(200+i,"Sản phẩm cuộn "+i,DEMO.minusDays(30+i),java.util.Collections.emptyList()));
            }
        });
        tap("Khám phá");
        var nextA=onView(withContentDescription("Ảnh tiếp theo của Bộ ảnh A"));
        var nextB=onView(withContentDescription("Ảnh tiếp theo của Bộ ảnh B"));
        checkCardImage("Bộ ảnh A",images[0]);
        checkCardImage("Bộ ảnh B",images[1]);
        onView(withContentDescription("Ảnh trước của Bộ ảnh A")).perform(click());
        checkCardImage("Bộ ảnh A",images[2]);
        nextA.perform(click(),click());
        nextB.perform(click());
        checkCardImage("Bộ ảnh A",images[1]);
        checkCardImage("Bộ ảnh B",images[2]);
        onView(withId(R.id.nav_explore)).check(matches(isDisplayed()));

        activity.getScenario().onActivity(a->((androidx.recyclerview.widget.RecyclerView)a.findViewById(R.id.items)).scrollToPosition(3));
        shown("Ảnh riêng");
        onView(withContentDescription("Ảnh tiếp theo của Ảnh riêng")).check(doesNotExist());
        activity.getScenario().onActivity(a->((androidx.recyclerview.widget.RecyclerView)a.findViewById(R.id.items)).scrollToPosition(24));
        nextA.check(doesNotExist());
        activity.getScenario().onActivity(a->((androidx.recyclerview.widget.RecyclerView)a.findViewById(R.id.items)).scrollToPosition(0));
        checkCardImage("Bộ ảnh A",images[1]);
        checkCardImage("Bộ ảnh B",images[2]);
        onView(withContentDescription("Dạng danh sách")).perform(click());
        checkCardImage("Bộ ảnh A",images[1]);
        nextA.perform(click());
        checkCardImage("Bộ ảnh A",images[2]);
    }

    private Product carouselProduct(int id,String name,java.time.LocalDate posted,java.util.List<String> images){
        return new Product(id,name,Art.CAMERA,10000,0,"Quận 1",1,"Chủ đồ","Điện tử","Mới","",false,
                Status.ACTIVE,posted,0,0,images,"");
    }

    private void checkCardImage(String product,String expected){
        onView(allOf(withId(R.id.image),hasSibling(withContentDescription("Ảnh tiếp theo của "+product))))
                .check((view,error)->{
                    if(error!=null)throw error;
                    assertEquals(expected,view.getTag());
                });
    }

    @Test public void thirdIterationLayoutsWorkInBothThemes(){
        startAtHome();
        verifyThirdIterationLayouts();
        activity.getScenario().onActivity(a->{a.reset(R.id.home);a.dark(true);});
        onView(withContentDescription("Chế độ sáng")).check(matches(isDisplayed()));
        verifyThirdIterationLayouts();
        activity.getScenario().onActivity(a->a.dark(false));
    }

    private void verifyThirdIterationLayouts(){
        verifyHomeHeader();
        tap("Khám phá");
        verifyExploreControls();
        var results=onView(withId(R.id.items));
        var sort=onView(withContentDescription(startsWith("Sắp xếp · ")));
        sort.check(matches(isDisplayed()));
        results.perform(swipeUp());
        activity.getScenario().onActivity(a->{
            var recycler=(androidx.recyclerview.widget.RecyclerView)a.findViewById(R.id.items);
            var manager=(androidx.recyclerview.widget.GridLayoutManager)recycler.getLayoutManager();
            assertTrue(manager.findFirstVisibleItemPosition()>0);
            recycler.scrollToPosition(0);
        });
        sort.check(matches(isDisplayed()));
        onView(allOf(withContentDescription("Yêu thích"),isDisplayed())).perform(click());
        onView(allOf(withText("Yêu thích"),isDisplayed())).check(matches(isDisplayed()));
        pressBack();

        tap("Tin nhắn");
        onView(withContentDescription("Tùy chọn cho Trần Quốc Lâm")).check((view,error)->{
            if(error!=null)throw error;
            View card=inboxCard(view);
            android.graphics.Rect cardRect=new android.graphics.Rect(),menuRect=new android.graphics.Rect();
            card.getGlobalVisibleRect(cardRect);
            view.getGlobalVisibleRect(menuRect);
            assertTrue(Math.abs(cardRect.centerY()-menuRect.centerY())<=1);
        });
        tap("Cá nhân");
        assertProfileIcon("Yêu thích",R.drawable.sb_ic_heart);
        assertProfileIcon("Thông báo",R.drawable.sb_ic_bell);
        assertProfileIcon("Đăng xuất",R.drawable.sb_ic_logout);
        onView(withText("Đăng xuất")).perform(scrollTo(),click());
        shown("Đăng xuất?");
        pressBack();
        onView(withText("Tài chính")).perform(scrollTo(),click());
        int[] width={0};
        for(String label:new String[]{"Tất cả","Thu","Chi","Cọc"}){
            onView(allOf(withText(label),isClickable())).perform(scrollTo()).check((view,error)->{
                if(error!=null)throw error;
                if(width[0]==0)width[0]=view.getWidth();
                assertEquals(width[0],view.getWidth());
                assertTextFits((TextView)view);
            });
        }
        onView(allOf(withText("Cọc"),isClickable())).perform(scrollTo(),click()).check(matches(isSelected()));
        onView(withText("Tiền cọc đang giữ")).perform(scrollTo()).check(matches(isDisplayed()));
        onView(withText("Phí thuê máy chiếu mini")).check(doesNotExist());
    }

    private void assertProfileIcon(String label,int drawable){
        onView(withText(label)).perform(scrollTo()).check((view,error)->{
            if(error!=null)throw error;
            var info=(LinearLayout)view.getParent();
            var icon=(android.widget.ImageView)((LinearLayout)info.getParent()).getChildAt(0);
            assertTrue(icon.getDrawable().getConstantState()!=null);
            assertTrue(icon.getImageTintList()!=null);
            var expected=new android.widget.ImageView(view.getContext());
            expected.setImageResource(drawable);
            assertNotNull(expected.getDrawable());
            assertEquals(expected.getDrawable().getIntrinsicWidth(),icon.getDrawable().getIntrinsicWidth());
            if(drawable==R.drawable.sb_ic_heart){
                var actualState=icon.getDrawable().getConstantState();
                assertEquals(expected.getDrawable().getConstantState().getClass(),actualState.getClass());
            }
        });
    }

    @Test public void productRatingAndCalendarWorkInBothThemes(){
        startAtHome();
        activity.getScenario().onActivity(a->{
            var review=new Transaction(900,1,"Fixture",Role.RENTER,DEMO.minusDays(30),1,220000,0);
            for(Step step:Step.values())assertTrue(review.confirm(step,step.role));
            review.review="4,2 ★  Mượn thử";
            a.model.state.transactions.add(review);
        });
        verifyRatingAndCalendar();
        activity.getScenario().onActivity(a->{a.reset(R.id.home);a.dark(true);});
        onView(withContentDescription("Chế độ sáng")).check(matches(isDisplayed()));
        verifyRatingAndCalendar();
        activity.getScenario().onActivity(a->a.dark(false));
    }

    @Test public void ratingFixturesRenderWholeFractionalAndMissingScores(){
        startAtHome();
        for(boolean dark:new boolean[]{false,true}){
            activity.getScenario().onActivity(a->{a.reset(R.id.home);a.dark(dark);});
            onView(withContentDescription("Tài chính")).perform(click());
            shown("Tài chính");
            pressBack();
            String[] ratings={"5,0","4,5","4,2","3,8","3,5","4,0"};
            int[][] fills={
                    {10000,10000,10000,10000,10000},{10000,10000,10000,10000,5000},
                    {10000,10000,10000,10000,2000},{10000,10000,10000,8000,0},
                    {10000,10000,10000,5000,0},{10000,10000,10000,10000,0}
            };
            for(int i=0;i<ratings.length;i++){
                String score=ratings[i];
                int[] expected=fills[i];
                activity.getScenario().onActivity(a->{
                    a.model.state.transactions.removeIf(t->t.id==901);
                    Transaction review=new Transaction(901,1,"Rating fixture",Role.RENTER,DEMO.minusDays(30),1,220000,0);
                    for(Step step:Step.values())assertTrue(review.confirm(step,step.role));
                    review.review=score+" ★  Fixture";
                    a.model.state.transactions.add(review);
                });
                openProduct(1);
                if(i==0)onView(withContentDescription("Báo cáo sản phẩm")).check((view,error)->{
                    if(error!=null)throw error;
                    LinearLayout menu=(LinearLayout)view.getParent();
                    View favorite=menu.getChildAt(0);
                    assertTrue(view.getLeft()>favorite.getRight());
                    assertEquals(favorite.getHeight(),view.getHeight());
                    assertTrue(view.isClickable()&&favorite.isClickable());
                });
                onView(withContentDescription(score+" trên 5 sao")).perform(scrollTo()).check((view,error)->{
                    if(error!=null)throw error;
                    assertStarFills((LinearLayout)view,expected);
                });
                pressBack();
            }
            tap("Cá nhân");
            onView(withContentDescription("Chưa có điểm trung bình")).perform(scrollTo()).check((view,error)->{
                if(error!=null)throw error;
                assertStarFills((LinearLayout)view,0,0,0,0,0);
                assertNull(view.getBackground());
            });
            activity.getScenario().onActivity(a->{
                Profile p=a.model.state.profile;
                a.model.state.profile=new Profile(p.name,p.email,p.phone,p.area,p.bio,p.photo,new UserRating(4.2,15));
                a.reset(R.id.home);
            });
            tap("Cá nhân");
            onView(withContentDescription("4,2 trên 5 sao, 15 đánh giá")).perform(scrollTo()).check((view,error)->{
                if(error!=null)throw error;
                LinearLayout rating=(LinearLayout)view;
                assertStarFills(rating,10000,10000,10000,10000,2000);
                assertNull(rating.getBackground());
                TextView label=(TextView)rating.getChildAt(5);
                assertEquals("4,2 (15 đánh giá)",label.getText().toString());
                assertTrue(label.getLineCount()<=2);
                assertTrue(label.getBottom()<=rating.getHeight());
            });
            activity.getScenario().onActivity(a->{
                Profile p=a.model.state.profile;
                a.model.state.profile=new Profile(p.name,p.email,p.phone,p.area,p.bio,p.photo);
            });
        }
        activity.getScenario().onActivity(a->a.dark(false));
    }

    @Test public void conversationPresenceAndNotificationReadActionsWorkInBothThemes(){
        startAtHome();
        String longName="Nguyễn Thị Minh Phương Thanh Trúc";
        for(boolean dark:new boolean[]{false,true}){
            activity.getScenario().onActivity(a->{
                a.reset(R.id.home);
                a.dark(dark);
                var state=a.model.state;
                Conversation online=new Conversation(1,longName,"NT",1,Message.text("Tin nhắn kiểm thử",false,"09:41"));
                online.presence=new Presence(true,null);
                Conversation offline=new Conversation(2,"Người đã rời mạng","NR",0,Message.text("Cuộc hẹn",false,"08:30"));
                offline.presence=new Presence(false,java.time.Instant.now().minusSeconds(15*60));
                Conversation unknown=new Conversation(3,"User","U",0,Message.text("Tin gần đây",false,"Vừa xong"));
                state.chats.clear();
                for(Conversation item:new Conversation[]{online,offline,unknown})state.chats.put(item.productId,item);
                state.notices.forEach(notice->notice.read=true);
                state.notices.get(0).read=false;
            });
            tap("Tin nhắn");
            shown(longName);
            shown("Đang hoạt động");
            shown("Hoạt động 15 phút trước");
            activity.getScenario().moveToState(androidx.lifecycle.Lifecycle.State.STARTED);
            activity.getScenario().onActivity(a->a.model.state.chats.get(2).presence=
                    new Presence(false,java.time.Instant.now().minusSeconds(5*60)));
            activity.getScenario().moveToState(androidx.lifecycle.Lifecycle.State.RESUMED);
            shown("Hoạt động 5 phút trước");
            activity.getScenario().onActivity(a->((androidx.recyclerview.widget.RecyclerView)a.findViewById(R.id.items))
                    .scrollToPosition(2));
            shown("Vừa xong");
            shown("Tin gần đây");
            onView(withText("User")).check((view,error)->{
                if(error!=null)throw error;
                assertEquals(3,((LinearLayout)view.getParent()).getChildCount());
                LinearLayout cardRow=(LinearLayout)view.getParent().getParent();
                var avatar=(android.widget.FrameLayout)cardRow.getChildAt(0);
                var initials=(TextView)avatar.getChildAt(0);
                int surface=((GradientDrawable)initials.getBackground()).getColor().getDefaultColor();
                assertEquals(view.getContext().getColor(R.color.sb_inbox_avatar_surface),surface);
                assertTrue(ColorUtils.calculateContrast(initials.getCurrentTextColor(),surface)>=4.5);
                assertEquals(Math.round(48*view.getResources().getDisplayMetrics().density),avatar.getWidth());
                assertEquals(avatar.getWidth(),avatar.getHeight());
            });
            activity.getScenario().onActivity(a->((androidx.recyclerview.widget.RecyclerView)a.findViewById(R.id.items))
                    .scrollToPosition(0));
            onView(withText(longName)).check((view,error)->{
                if(error!=null)throw error;
                TextView name=(TextView)view;
                assertEquals(1,name.getLineCount());
                assertNull(name.getBackground());
                float density=view.getResources().getDisplayMetrics().density;
                int inset=Math.round(6*density);
                assertEquals(Math.min(Math.round(8*density),name.getHeight()-name.getLineHeight()),name.getPaddingTop());
                assertEquals(0,name.getPaddingBottom());
                assertEquals(0,name.getPaddingStart());
                assertTrue(name.getHeight()>=name.getLineHeight()+name.getPaddingTop());
                TextView oldName=new TextView(view.getContext());
                oldName.setTextSize(14);
                oldName.setIncludeFontPadding(false);
                oldName.setTypeface(name.getTypeface());
                oldName.setLineSpacing(Math.round(2*density),1f);
                assertTrue(name.getTextSize()>oldName.getTextSize());
                LinearLayout cardRow=(LinearLayout)name.getParent().getParent();
                LinearLayout words=(LinearLayout)name.getParent();
                View preview=words.getChildAt(words.getChildCount()-1);
                View actions=words.getChildAt(words.getChildCount()-2);
                assertEquals(Math.max(preview.getHeight(),oldName.getLineHeight()+inset),name.getHeight());
                assertTrue(name.getBottom()<=actions.getTop());
                assertEquals(actions.getBottom(),preview.getTop());
                View card=(View)cardRow.getParent();
                assertEquals(card.getWidth()-card.getPaddingStart()-card.getPaddingEnd(),cardRow.getWidth());
                assertEquals(card.getPaddingTop()+cardRow.getHeight()+card.getPaddingBottom(),card.getHeight());
                android.widget.FrameLayout avatar=(android.widget.FrameLayout)cardRow.getChildAt(0);
                View dot=avatar.getChildAt(1);
                assertEquals(view.getContext().getColor(R.color.sb_success),
                        ((GradientDrawable)dot.getBackground()).getColor().getDefaultColor());
            });
            activity.getScenario().onActivity(a->a.open(R.id.notifications,new Bundle()));
            onView(allOf(withContentDescription("Chưa đọc"),isDisplayed())).check((view,error)->{
                if(error!=null)throw error;
                assertTrue(view.getWidth()>0);
                assertEquals(view.getWidth(),view.getHeight());
                assertEquals(view.getContext().getColor(R.color.sb_error),
                        ((GradientDrawable)view.getBackground()).getColor().getDefaultColor());
            });
            onView(withContentDescription("Đánh dấu tất cả đã đọc")).perform(click());
            onView(withContentDescription("Chưa đọc")).check(doesNotExist());
            activity.getScenario().onActivity(a->assertTrue(a.model.state.notices.stream().allMatch(notice->notice.read)));
        }
        activity.getScenario().onActivity(a->a.dark(false));
    }

    private void verifyRatingAndCalendar(){
        openProduct(2);
        onView(withContentDescription("Chưa có điểm trung bình")).perform(scrollTo()).check((view,error)->{
            if(error!=null)throw error;
            assertStarFills((LinearLayout)view,0,0,0,0,0);
        });
        pressBack();
        openProduct(1);
        onView(withContentDescription("4,2 trên 5 sao")).perform(scrollTo()).check((view,error)->{
            if(error!=null)throw error;
            assertStarFills((LinearLayout)view,10000,10000,10000,10000,2000);
        });

        var previous=onView(withContentDescription("Tháng trước"));
        previous.perform(scrollTo()).check((view,error)->{
            if(error!=null)throw error;
            var ripple=(RippleDrawable)view.getBackground();
            assertEquals(1,ripple.getNumberOfLayers());
            assertNotNull(ripple.findDrawableByLayerId(android.R.id.mask));
        }).perform(click());
        onView(withText("Tháng 11/2026")).perform(scrollTo()).check(matches(isDisplayed()));
        onView(withContentDescription("Tháng sau")).perform(scrollTo(),click());

        var reserved=calendarDay("13/12/2026","Đã có người thuê");
        reserved.perform(scrollTo()).check((view,error)->{
            if(error!=null)throw error;
            assertFalse(view.isEnabled());
            assertFalse(view.isClickable());
            assertEquals(view.getContext().getColor(R.color.sb_calendar_busy),
                    ((GradientDrawable)view.getBackground()).getColor().getDefaultColor());
        });
        calendarDay("08/12/2026","Còn trống").perform(scrollTo(),click());
        onView(withText(startsWith("Thuê 1 ngày"))).perform(scrollTo()).check(matches(isDisplayed()));
        calendarDay("08/12/2026","Đã chọn").perform(scrollTo(),click());
        calendarDay("08/12/2026","Còn trống").check(matches(isDisplayed()));

        calendarDay("09/12/2026","Còn trống").perform(scrollTo(),click());
        calendarDay("11/12/2026","Còn trống").perform(scrollTo(),click());
        for(String day:new String[]{"09/12/2026","10/12/2026","11/12/2026"}){
            calendarDay(day,"Đã chọn").perform(scrollTo()).check(matches(isSelected()));
        }
        calendarDay("11/12/2026","Đã chọn").perform(scrollTo(),click());
        for(String day:new String[]{"09/12/2026","10/12/2026","11/12/2026"}){
            calendarDay(day,"Còn trống").perform(scrollTo()).check(matches(not(isSelected())));
        }
        onView(withText("Chọn ngày nhận và ngày trả để xem chi phí.")).perform(scrollTo()).check(matches(isDisplayed()));
        reserved.check((view,error)->assertFalse(view.isEnabled()));

        calendarDay("12/12/2026","Còn trống").perform(scrollTo(),click());
        calendarDay("15/12/2026","Còn trống").perform(scrollTo(),click());
        calendarDay("12/12/2026","Còn trống").perform(scrollTo()).check(matches(not(isSelected())));
        calendarDay("15/12/2026","Đã chọn").perform(scrollTo()).check(matches(isSelected()));
        tap("Yêu cầu giao dịch");
        onView(allOf(withText("▣ 15/12/2026"),hasSibling(withText("Ngày nhận")))).check(matches(isDisplayed()));
        onView(allOf(withText("▣ 15/12/2026"),hasSibling(withText("Ngày trả")))).check(matches(isDisplayed()));
    }

    private void openProduct(int id){
        activity.getScenario().onActivity(a->{
            Bundle args=new Bundle();
            args.putInt("id",id);
            a.open(R.id.product,args);
        });
    }

    private androidx.test.espresso.ViewInteraction calendarDay(String date,String state){
        return onView(withContentDescription(date+" · "+state));
    }

    private void assertStarFills(LinearLayout row,int... levels){
        assertEquals(6,row.getChildCount());
        for(int i=0;i<levels.length;i++){
            var star=(android.widget.ImageView)row.getChildAt(i);
            var layers=(android.graphics.drawable.LayerDrawable)star.getDrawable();
            assertEquals(levels[i],layers.getDrawable(0).getLevel());
            assertNotNull(layers.getDrawable(1));
        }
    }

    @Test public void progressiveMilestonesFollowConfirmedStepsInBothThemes(){
        startAtHome();
        verifyMilestoneProgress(901);
        activity.getScenario().onActivity(a->{a.reset(R.id.home);a.dark(true);});
        onView(withContentDescription("Chế độ sáng")).check(matches(isDisplayed()));
        verifyMilestoneProgress(902);
        activity.getScenario().onActivity(a->a.dark(false));
    }

    private void verifyMilestoneProgress(int id){
        activity.getScenario().onActivity(a->{
            a.model.state.transactions.add(new Transaction(id,1,"Kiểm tra",Role.RENTER,
                    DEMO.plusDays(7),1,220000,0));
        });
        showTransaction(id);
        verifyMarker("Gửi yêu cầu",R.string.sb_progress_sent);
        assertConfirmation("Chủ đồ chấp nhận",false);
        milestoneTitle("Chủ đồ chấp nhận").check(doesNotExist());
        verifyMarker("Thanh toán & đặt cọc",R.string.sb_progress_upcoming);
        verifyMarker("Bàn giao đồ",R.string.sb_progress_upcoming);
        verifyMarker("Đang thuê",R.string.sb_progress_upcoming);
        verifyMarker("Trả đồ",R.string.sb_progress_upcoming);
        verifyMarker("Hoàn tất",R.string.sb_progress_upcoming);
        onView(withText("Mô phỏng chủ đồ: Duyệt yêu cầu")).perform(click());
        tap("Xác nhận");

        verifyMarker("Gửi yêu cầu",R.string.sb_progress_complete);
        assertConfirmation("Chủ đồ chấp nhận",true);
        verifyMarker("Thanh toán & đặt cọc",R.string.sb_progress_current);
        assertConfirmation("Người thuê đã thanh toán",false);
        assertConfirmation("Chủ đồ đã nhận tiền",false);
        verifyMarker("Bàn giao đồ",R.string.sb_progress_upcoming);

        tap("Xem thanh toán & đặt cọc");
        tap("Tôi đã thanh toán");
        tap("Xác nhận");
        pressBack();
        assertConfirmation("Người thuê đã thanh toán",true);
        assertConfirmation("Chủ đồ đã nhận tiền",false);
        verifyMarker("Thanh toán & đặt cọc",R.string.sb_progress_current);

        tap("Xem thanh toán & đặt cọc");
        tap("Mô phỏng chủ đồ: Xác nhận đã nhận tiền");
        tap("Xác nhận");
        tap("Về chi tiết giao dịch");
        assertConfirmation("Chủ đồ đã nhận tiền",true);
        verifyMarker("Thanh toán & đặt cọc",R.string.sb_progress_complete);
        verifyMarker("Bàn giao đồ",R.string.sb_progress_current);
        verifyMarker("Đang thuê",R.string.sb_progress_upcoming);

        confirmTestSteps(id,Step.HANDED,Step.RECEIVED_ITEM);
        showTransaction(id);
        verifyMarker("Bàn giao đồ",R.string.sb_progress_complete);
        verifyMarker("Đang thuê",R.string.sb_progress_current);
        verifyMarker("Trả đồ",R.string.sb_progress_upcoming);

        confirmTestSteps(id,Step.RETURNED);
        showTransaction(id);
        verifyMarker("Đang thuê",R.string.sb_progress_complete);
        verifyMarker("Trả đồ",R.string.sb_progress_current);
        assertConfirmation("Người thuê đã trả đồ",true);
        assertConfirmation("Chủ đồ đã nhận lại",false);
        verifyMarker("Hoàn tất",R.string.sb_progress_upcoming);

        confirmTestSteps(id,Step.RECEIVED_BACK);
        showTransaction(id);
        verifyMarker("Trả đồ",R.string.sb_progress_complete);
        verifyMarker("Hoàn tất",R.string.sb_progress_complete);
    }

    private void showTransaction(int id){
        activity.getScenario().onActivity(a->{
            a.reset(R.id.home);
            Bundle args=new Bundle();
            args.putInt("id",id);
            a.open(R.id.tx_detail,args);
        });
    }

    private void confirmTestSteps(int id,Step... steps){
        activity.getScenario().onActivity(a->{
            Transaction transaction=a.model.state.transaction(id);
            for(Step step:steps)assertTrue(a.model.confirm(transaction,step,step.role));
        });
    }

    private androidx.test.espresso.ViewInteraction milestoneTitle(String label){
        return onView(allOf(withId(R.id.milestone_title),withText(label)));
    }

    private void verifyMarker(String label,int status){
        milestoneTitle(label).perform(scrollTo()).check((view,error)->{
            if(error!=null)throw error;
            var root=(View)((View)view.getParent()).getParent();
            var marker=(android.widget.ImageView)root.findViewById(R.id.milestone_marker);
            View connector=root.findViewById(R.id.milestone_connector);
            TextView state=root.findViewById(R.id.milestone_state);
            boolean completed=status==R.string.sb_progress_complete;
            assertEquals(marker.getWidth(),marker.getHeight());
            assertEquals(completed,marker.getDrawable()!=null);
            assertTrue(connector.getHeight()>0);
            if(completed&&"Hoàn tất".equals(label))assertEquals(View.GONE,state.getVisibility());
            else assertEquals(view.getContext().getString(status),state.getText().toString());
            int fill=completed?R.color.sb_progress_complete_surface:status==R.string.sb_progress_upcoming?
                    R.color.sb_paper:R.color.sb_tint;
            assertEquals(view.getContext().getColor(fill),
                    ((GradientDrawable)marker.getBackground()).getColor().getDefaultColor());
        });
    }

    private void assertConfirmation(String label,boolean confirmed){
        int result=confirmed?R.string.sb_progress_complete:R.string.sb_progress_pending;
        onView(allOf(withText(result),hasSibling(withText(label)))).perform(scrollTo()).check((view,error)->{
            if(error!=null)throw error;
            var status=(TextView)view;
            assertEquals(view.getContext().getColor(confirmed?R.color.sb_success:R.color.sb_warning),
                    status.getCurrentTextColor());
            assertTrue(status.getRight()>((LinearLayout)status.getParent()).getChildAt(0).getRight());
            if("Chủ đồ chấp nhận".equals(label)){
                LinearLayout group=(LinearLayout)status.getParent().getParent();
                TextView title=group.findViewById(R.id.milestone_title);
                assertEquals("Gửi yêu cầu",title.getText().toString());
                assertTrue(((TextView)((LinearLayout)status.getParent()).getChildAt(0)).getTextSize()<title.getTextSize());
            }
        });
    }

    @Test public void splashUsesLauncherArtwork(){
        activity.getScenario().onActivity(a->{
            View splash=a.getLayoutInflater().inflate(R.layout.screen_splash,null,false);
            var logo=(android.widget.ImageView)splash.findViewById(R.id.splash_logo);
            var icon=a.getDrawable(R.mipmap.ic_launcher);
            assertNotNull(icon);
            assertNotNull(logo.getDrawable());
            assertEquals(icon.getConstantState().getClass(),logo.getDrawable().getConstantState().getClass());
            assertNull(logo.getBackground());
            if(android.os.Build.VERSION.SDK_INT>=31){
                var value=new android.util.TypedValue();
                assertTrue(a.getTheme().resolveAttribute(android.R.attr.windowSplashScreenAnimatedIcon,value,true));
                assertEquals(R.mipmap.ic_launcher,value.resourceId);
            }
        });
    }

    @Test public void lastDividersAndDepositSpacing(){
        startAtHome();
        tap("Cá nhân");
        verifyTrailingDivider("Đăng xuất",null);
        verifyTrailingDivider("Về ShareBox","Đăng xuất");
        onView(withText("Cài đặt")).perform(scrollTo(),click());
        verifyTrailingDivider("Địa chỉ của tôi",null);
        verifyTrailingDivider("Quản lý quyền riêng tư",null);
        verifyTrailingDivider("Trạng thái danh sách",null);
        verifyTrailingDivider("Về ShareBox","Trạng thái danh sách");
        tap("Trang chủ");
        onView(withContentDescription(R.string.sb_home_finance)).perform(click());
        onView(withText("Đang giữ")).perform(scrollTo()).check((view,error)->{
            if(error!=null)throw error;
            var group=(LinearLayout)((View)view.getParent()).getParent();
            assertEquals(3,group.getChildCount());
            int gap=group.getChildAt(1).getLeft()-group.getChildAt(0).getRight();
            assertTrue(gap>0);
            assertEquals(gap,group.getChildAt(2).getLeft()-group.getChildAt(1).getRight());
        });
    }

    private void verifyTrailingDivider(String menu,String next){
        onView(withText(menu)).perform(scrollTo()).check((view,error)->{
            if(error!=null)throw error;
            View row=(View)((View)view.getParent()).getParent();
            var group=(LinearLayout)row.getParent();
            if(next==null)assertSame(row,group.getChildAt(group.getChildCount()-1));
            else{
                assertEquals(View.class,group.getChildAt(group.indexOfChild(row)+1).getClass());
                var nextRow=(LinearLayout)group.getChildAt(group.indexOfChild(row)+2);
                assertEquals(next,((TextView)((LinearLayout)nextRow.getChildAt(1)).getChildAt(0)).getText().toString());
            }
        });
    }

    private long unreadForCamera(){
        long[] unread={0};
        activity.getScenario().onActivity(a->unread[0]=a.model.state.chats.get(1).unread);
        return unread[0];
    }

    private static EditText passwordInput(ImageButton toggle){
        return ((LinearLayout)toggle.getParent()).findViewById(R.id.password_input);
    }

    private static Bitmap iconImage(ImageButton button){
        Bitmap image=Bitmap.createBitmap(button.getWidth(),button.getHeight(),Bitmap.Config.ARGB_8888);
        button.getDrawable().draw(new Canvas(image));
        return image;
    }

    private void stage(Stage expected){
        activity.getScenario().onActivity(a->assertEquals(expected,a.model.state.transaction(1).stage()));
    }
    private static void confirm(String label){
        tap(label);
        tap("Xác nhận");
    }

    private static void tap(String label) {
        onView(allOf(withText(label),isDisplayed())).perform(click());
    }
    private static void shown(String label) {
        long until=android.os.SystemClock.uptimeMillis()+12000;
        NoMatchingViewException last=null;
        do{
            try{
                onView(allOf(withText(label),isDisplayed())).check(matches(isDisplayed()));
                return;
            }catch(NoMatchingViewException wait){last=wait;android.os.SystemClock.sleep(150);}
        }while(android.os.SystemClock.uptimeMillis()<until);
        throw last;
    }
}
