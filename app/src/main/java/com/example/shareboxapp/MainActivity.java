package com.example.shareboxapp;

import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.LayerDrawable;
import android.os.Bundle;
import android.view.View;
import android.view.WindowManager;
import android.widget.TextView;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.app.AppCompatDelegate;
import androidx.core.content.ContextCompat;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.lifecycle.ViewModelProvider;
import androidx.navigation.NavController;
import androidx.navigation.NavOptions;
import androidx.navigation.fragment.NavHostFragment;
import com.example.shareboxapp.data.Models;

import java.util.HashMap;
import java.util.Map;
import com.example.shareboxapp.databinding.ActivityMainBinding;
import com.example.shareboxapp.ui.ScreenFragmentFactory;
import com.example.shareboxapp.ui.ShareBoxViewModel;
import com.example.shareboxapp.ui.SupabaseSessionViewModel;
import com.example.shareboxapp.ui.auth.SplashFragment;
import com.example.shareboxapp.ui.account.PhoneReminder;
import com.example.shareboxapp.ui.listing.ListingEditorFragment;

public final class MainActivity extends AppCompatActivity {
    private ActivityMainBinding binding;
    private NavController nav;
    private NavHostFragment navHost;
    public ShareBoxViewModel model;
    private SupabaseSessionViewModel authSession;
    private int current = R.id.splash, tab = R.id.home;
    private boolean keyboard;
    private final androidx.lifecycle.MutableLiveData<Boolean> imeVisible = new androidx.lifecycle.MutableLiveData<>(false);
    public androidx.lifecycle.LiveData<Boolean> imeVisible() { return imeVisible; }
    private String pendingNotice;
    private final androidx.activity.result.ActivityResultLauncher<String> notificationPermission =
            registerForActivityResult(new androidx.activity.result.contract.ActivityResultContracts.RequestPermission(),
                    granted -> { /* In-app alerts remain available on denial. */ });

    private void promptForNotifications() {
        if (android.os.Build.VERSION.SDK_INT < 33 || model.sessionUid() == null
                || authSession.current().stage != SupabaseSessionViewModel.Stage.READY
                || current == R.id.splash || current == R.id.auth || current == R.id.verify_email
                || !getLifecycle().getCurrentState().isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) return;
        if (checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)
                == android.content.pm.PackageManager.PERMISSION_GRANTED) return;
        var prefs = getPreferences(MODE_PRIVATE);
        if (prefs.getBoolean("notification_prompted",false)) return;
        prefs.edit().putBoolean("notification_prompted",true).apply();
        notificationPermission.launch(android.Manifest.permission.POST_NOTIFICATIONS);
    }

    private void routeNotice() {
        if (pendingNotice == null || authSession.current().stage != SupabaseSessionViewModel.Stage.READY
                || current == R.id.splash || current == R.id.auth || current == R.id.verify_email
                || !getLifecycle().getCurrentState().isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)
                || getSupportFragmentManager().isStateSaved()) return;
        Models.Notice notice = model.notificationTarget(pendingNotice);
        if (notice == null || notice.target == 0) return;
        boolean chat = notice.type == Models.NoticeType.CHAT;
        if (chat ? !model.state.chats.containsKey(notice.target) : !model.liveRentals.containsKey(notice.target)) return;
        pendingNotice = null;
        Bundle args = new Bundle();
        args.putInt("id", notice.target);
        open(chat ? R.id.chat : R.id.tx_detail, args);
    }

    private void processNotifications() {
        if (isDestroyed() || isFinishing()) return;
        var manager = getSupportFragmentManager();
        if (manager.findFragmentByTag("phoneReminder") != null) return;
        if (current == R.id.home && !manager.isStateSaved()
                && getLifecycle().getCurrentState().isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)
                && authSession.needsPhoneReminder(model.sessionUid())) {
            PhoneReminder.create(model.sessionUid()).showNow(manager, "phoneReminder");
            return;
        }
        routeNotice();
        promptForNotifications();
    }

    @Override protected void onCreate(Bundle state) {
        getSupportFragmentManager().setFragmentFactory(new ScreenFragmentFactory());
        super.onCreate(state);
        ViewModelProvider models = new ViewModelProvider(this);
        model = models.get(ShareBoxViewModel.class);
        authSession = models.get(SupabaseSessionViewModel.class);
        model.attach(authSession);
        SupabaseSessionViewModel.State session = authSession.current();
        model.setSessionIdentity(session.account);
        if (state != null) tab = state.getInt("tab", R.id.home);
        binding = ActivityMainBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        WindowCompat.getInsetsController(getWindow(), binding.root).setAppearanceLightStatusBars(!model.state.dark);
        WindowCompat.getInsetsController(getWindow(), binding.root).setAppearanceLightNavigationBars(!model.state.dark);
        ViewCompat.setOnApplyWindowInsetsListener(binding.root, (view, insets) -> {
            var bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            var ime = insets.getInsets(WindowInsetsCompat.Type.ime());
            keyboard = insets.isVisible(WindowInsetsCompat.Type.ime());
            if (imeVisible.getValue() != keyboard) imeVisible.setValue(keyboard);
            view.setPadding(bars.left, bars.top, bars.right, Math.max(bars.bottom, ime.bottom));
            chrome();
            return WindowInsetsCompat.CONSUMED;
        });
        navHost = (NavHostFragment) getSupportFragmentManager().findFragmentById(R.id.nav_host);
        if (navHost == null) throw new IllegalStateException("Thiếu bộ điều hướng");
        nav = navHost.getNavController();
        nav.addOnDestinationChangedListener((controller, destination, args) -> {
            current = destination.getId();
            binding.navHost.setVisibility(accessible(current) ? View.VISIBLE : View.INVISIBLE);
            if (!accessible(current)) {
                binding.root.post(() -> {
                    if (!isFinishing() && !isDestroyed() && !accessible(current)) reset(authDestination());
                });
            }
            if (isTab(current)) tab = current;
            binding.root.post(this::processNotifications);
            chrome();
            if (current == R.id.notifications) model.ensureNotifications();
        });
        binding.navHome.setOnClickListener(v -> openTab(R.id.home));
        binding.navExplore.setOnClickListener(v -> openTab(R.id.explore));
        binding.navChat.setOnClickListener(v -> openTab(R.id.chats));
        binding.navProfile.setOnClickListener(v -> openTab(R.id.profile));
        binding.navCreate.setOnClickListener(v -> {
            if (current != R.id.create_product) open(R.id.create_product, null);
        });
        authSession.observe().observe(this, this::updateSessionNavigation);
        pendingNotice = com.example.shareboxapp.ui.notifications.ShareBoxSystemNotifier.consume(getIntent());
        if (pendingNotice == null && state != null) pendingNotice = state.getString("pendingNotice");
        model.changes().observe(this, s -> {
            chrome();
            if (pendingNotice != null) binding.root.post(this::routeNotice);
        });
        getSupportFragmentManager().setFragmentResultListener("phoneReminderClosed", this,
                (key, result) -> binding.root.post(this::processNotifications));
        handleEmailConfirmation(getIntent());
    }

    @Override protected void onStart() {
        super.onStart();
        if (model != null && model.sessionUid() != null) {
            model.connectNoticeRealtime();
            model.resumeData();
        }
    }

    @Override protected void onResume() {
        super.onResume();
        binding.root.post(this::processNotifications);
        authSession.checkEmailVerification();
    }

    @Override protected void onStop() {
        if (model != null) {
            model.disconnectNoticeRealtime();
        }
        super.onStop();
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        pendingNotice = com.example.shareboxapp.ui.notifications.ShareBoxSystemNotifier.consume(intent);
        binding.root.post(this::routeNotice);
        handleEmailConfirmation(intent);
    }

    private void handleEmailConfirmation(Intent intent) {
        if (Intent.ACTION_VIEW.equals(intent.getAction()) && authSession.openEmailConfirmation(intent.getData())) {
            intent.setData(null);
        }
    }

    public SupabaseSessionViewModel authSession() {
        return authSession;
    }

    private boolean accessible(int destination) {
        if (destination == R.id.admin_disputes) return authSession.isAdmin();
        if (destination == R.id.verify_email) {
            return authSession.current().stage == SupabaseSessionViewModel.Stage.VERIFY_EMAIL;
        }
        return destination == R.id.splash || destination == R.id.auth ||
                authSession.current().stage == SupabaseSessionViewModel.Stage.READY;
    }

    private int authDestination() {
        switch (authSession.current().stage) {
            case CHECKING: return R.id.splash;
            case VERIFY_EMAIL: return R.id.verify_email;
            default: return R.id.auth;
        }
    }

    private void updateSessionNavigation(SupabaseSessionViewModel.State session) {
        boolean changedAccount = model.setSessionIdentity(session.account);
        if (changedAccount) {
            for (int route : new int[]{R.id.home, R.id.explore, R.id.chats, R.id.profile}) {
                nav.clearBackStack(route);
            }
        }
        int target;
        if (session.stage == SupabaseSessionViewModel.Stage.READY) {
            if (!(current == R.id.auth || current == R.id.verify_email || current == R.id.splash || changedAccount)) return;
            target = R.id.home;
        } else {
            target = authDestination();
            if (current == target) return;
        }

        if (current == R.id.splash) {
            // A fast session result may arrive before the splash view has resumed.
            var screen = navHost.getChildFragmentManager().getPrimaryNavigationFragment();
            if (screen instanceof SplashFragment) ((SplashFragment) screen).finishWhenReady();
            return;
        }
        reset(target);
    }

    public void onSplashComplete(SplashFragment splash) {
        if (current != R.id.splash || !splash.isResumed() || isFinishing() || isDestroyed()
                || navHost.getChildFragmentManager().isStateSaved()
                || navHost.getChildFragmentManager().getPrimaryNavigationFragment() != splash) return;
        // Re-evaluate the destination in case the session changed during the hold.
        var stage = authSession.current().stage;
        if (stage == SupabaseSessionViewModel.Stage.CHECKING) return;
        reset(stage == SupabaseSessionViewModel.Stage.READY ? R.id.home : authDestination());
    }

    public boolean showsHomeAiShortcut() {
        return getPreferences(MODE_PRIVATE).getBoolean("home_ai_shortcut", true);
    }

    public void setHomeAiShortcut(boolean enabled) {
        getPreferences(MODE_PRIVATE).edit().putBoolean("home_ai_shortcut", enabled).apply();
    }

    private boolean isTab(int id) {
        return id == R.id.home || id == R.id.explore || id == R.id.chats || id == R.id.profile;
    }

    private boolean bottom(int id) {
        return isTab(id) || id == R.id.create_product || id == R.id.finance || id == R.id.transactions || id == R.id.notifications ||
                id == R.id.wishlist || id == R.id.my_products || id == R.id.settings || id == R.id.states;
    }

    private void chrome() {
        if (binding == null || model == null) return;
        // Root insets already reserve the keyboard height for both search tabs.
        boolean searchTab = current == R.id.home || current == R.id.explore;
        int navVisibility = (searchTab || !keyboard) && bottom(current) && accessible(current)
                ? View.VISIBLE : View.GONE;
        binding.bottomNav.setVisibility(navVisibility);
        navIcon(binding.navHome, R.drawable.sb_ic_home, R.id.home);
        navIcon(binding.navExplore, R.drawable.sb_ic_explore, R.id.explore);
        binding.navCreate.setSelected(current == R.id.create_product);
        navIcon(binding.navChat, R.drawable.sb_ic_chat, R.id.chats);
        navIcon(binding.navProfile, R.drawable.sb_ic_profile, R.id.profile);
        binding.bottomNav.showSelection(navVisibility == View.VISIBLE ? selectedNavItem() : null);
    }

    private View selectedNavItem() {
        if (binding.navCreate.isSelected()) return binding.navCreate;
        if (binding.navExplore.isSelected()) return binding.navExplore;
        if (binding.navChat.isSelected()) return binding.navChat;
        if (binding.navProfile.isSelected()) return binding.navProfile;
        return binding.navHome;
    }

    private int unreadChatCount() {
        if (model == null || model.state == null) return 0;
        Map<Integer, Integer> alertsByThread = new HashMap<>();
        for (Models.Notice notice : model.state.notices) {
            if (!notice.read && notice.type == Models.NoticeType.CHAT) {
                alertsByThread.merge(notice.target, 1, Integer::sum);
            }
        }
        int count = 0;
        for (Models.Conversation thread : model.state.chats.values()) {
            // The inbox reports an unread flag. Alerts can refine the count only for unread threads.
            if (thread.unread > 0 && !thread.hiddenInInbox) {
                count += Math.max(thread.unread, alertsByThread.getOrDefault(thread.id, 0));
            }
        }
        return count;
    }

    private void navIcon(TextView v, int icon, int destination) {
        boolean selected = current == R.id.create_product ? destination == R.id.create_product : tab == destination;
        int tint = ContextCompat.getColor(this, selected ? R.color.sb_accent : R.color.sb_muted);
        Drawable d = ContextCompat.getDrawable(this, icon);
        if (d != null) {
            d = d.mutate();
            d.setTintList(ColorStateList.valueOf(tint));
            int size = dp(22);
            d.setBounds(0, 0, size, size);

            int badgeCount = (destination == R.id.chats) ? unreadChatCount() : 0;
            if (badgeCount > 0) {
                Drawable badge = createBadgeDrawable(badgeCount);
                LayerDrawable layered = new LayerDrawable(new Drawable[]{d, badge});
                layered.setBounds(0, 0, size, size);
                v.setCompoundDrawables(null, layered, null, null);
            } else {
                v.setCompoundDrawables(null, d, null, null);
            }
        }
        v.setPadding(dp(4), dp(7), dp(4), dp(5));
        v.setCompoundDrawablePadding(dp(3));
        v.setTextColor(tint);
        v.setTypeface(Typeface.DEFAULT, selected ? Typeface.BOLD : Typeface.NORMAL);
        v.setSelected(selected);
    }

    private Drawable createBadgeDrawable(int count) {
        String label = count > 9 ? "9+" : String.valueOf(count);
        int bgColor = ContextCompat.getColor(this, R.color.sb_error);
        float density = getResources().getDisplayMetrics().density;
        return new Drawable() {
            private final Paint circlePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
            private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

            {
                circlePaint.setColor(bgColor);
                textPaint.setColor(0xFFFFFFFF);
                textPaint.setTypeface(Typeface.DEFAULT_BOLD);
                textPaint.setTextAlign(Paint.Align.CENTER);
                textPaint.setTextSize(8.5f * density);
            }

            @Override public void draw(Canvas canvas) {
                Rect b = getBounds();
                float radius = (label.length() > 1 ? 7.5f : 6.5f) * density;
                float cx = b.right - radius * 0.55f;
                float cy = b.top + radius * 0.65f;
                canvas.drawCircle(cx, cy, radius, circlePaint);
                Paint.FontMetrics fm = textPaint.getFontMetrics();
                float textY = cy - (fm.ascent + fm.descent) / 2f;
                canvas.drawText(label, cx, textY, textPaint);
            }

            @Override public void setAlpha(int alpha) {
                circlePaint.setAlpha(alpha);
                textPaint.setAlpha(alpha);
            }

            @Override public void setColorFilter(ColorFilter cf) {
                circlePaint.setColorFilter(cf);
                textPaint.setColorFilter(cf);
            }

            @Override public int getOpacity() {
                return PixelFormat.TRANSLUCENT;
            }
        };
    }

    private int dp(int px) {
        return (int) (px * getResources().getDisplayMetrics().density + .5f);
    }

    public void open(int destination, Bundle args) {
        if (!accessible(destination)) return;
        if (destination == current && args == null) return;
        NavOptions.Builder options = new NavOptions.Builder().setLaunchSingleTop(true);
        if (current == R.id.create_product && destination == R.id.my_products) {
            var previous = nav.getPreviousBackStackEntry();
            if (previous != null && previous.getDestination().getId() == destination) {
                nav.popBackStack();
                return;
            }
            options.setPopUpTo(R.id.create_product, true);
        }
        nav.navigate(destination, args, options.build());
    }

    public void openTab(int destination) {
        if (!accessible(destination)) return;
        var screen = navHost.getChildFragmentManager().getPrimaryNavigationFragment();
        if (current == R.id.create_product && screen instanceof ListingEditorFragment) {
            ((ListingEditorFragment) screen).requestLeave(() -> openTabAfterDiscard(destination));
            return;
        }
        openTabAfterDiscard(destination);
    }

    private void openTabAfterDiscard(int destination) {
        // Remove the temporary route before saving the outgoing tab stack.
        if (current == R.id.create_product) nav.popBackStack();
        if (tab == destination && current == destination) return;
        if (tab == destination && isTab(destination) && nav.popBackStack(destination, false)) return;
        boolean saveOutgoing = tab != R.id.profile;
        boolean restore = destination != R.id.profile;
        if (!restore) nav.clearBackStack(R.id.profile);
        tab = destination;
        nav.navigate(destination, null, new NavOptions.Builder().setPopUpTo(R.id.home, false, saveOutgoing)
                .setRestoreState(restore).setLaunchSingleTop(true).build());
        // Tab state written by an older app version may still contain a listing draft.
        if (current == R.id.create_product) nav.popBackStack();
    }

    public void reset(int destination) {
        if (!accessible(destination)) destination = authDestination();
        nav.navigate(destination, null, new NavOptions.Builder().setPopUpTo(R.id.sharebox_graph, true)
                .setLaunchSingleTop(true).build());
    }

    public boolean back() {
        return nav.popBackStack();
    }

    public void dark(boolean dark) {
        if (model.state.dark == dark) return;
        model.state.dark = dark;
        model.changed();
        AppCompatDelegate.setDefaultNightMode(dark ? AppCompatDelegate.MODE_NIGHT_YES : AppCompatDelegate.MODE_NIGHT_NO);
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        out.putInt("tab", tab);
        out.putString("pendingNotice", pendingNotice);
        super.onSaveInstanceState(out);
    }
}
