package com.example.shareboxapp.ui;

import androidx.annotation.NonNull;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentFactory;
import com.example.shareboxapp.ui.account.EditProfileFragment;
import com.example.shareboxapp.ui.account.ProfileFragment;
import com.example.shareboxapp.ui.account.SettingsFragment;
import com.example.shareboxapp.ui.auth.AuthenticationFragment;
import com.example.shareboxapp.ui.auth.SplashFragment;
import com.example.shareboxapp.ui.auth.VerifyEmailFragment;
import com.example.shareboxapp.ui.catalog.ExploreFragment;
import com.example.shareboxapp.ui.catalog.HomeFragment;
import com.example.shareboxapp.ui.catalog.ProductDetailFragment;
import com.example.shareboxapp.ui.catalog.WishlistFragment;
import com.example.shareboxapp.ui.finance.FinanceFragment;
import com.example.shareboxapp.ui.listing.ListingEditorFragment;
import com.example.shareboxapp.ui.listing.MyListingsFragment;
import com.example.shareboxapp.ui.messaging.AiChatFragment;
import com.example.shareboxapp.ui.messaging.BoxChatFragment;
import com.example.shareboxapp.ui.messaging.InboxFragment;
import com.example.shareboxapp.ui.notifications.NotificationsFragment;
import com.example.shareboxapp.ui.transactions.PaymentFragment;
import com.example.shareboxapp.ui.transactions.TransactionDetailFragment;
import com.example.shareboxapp.ui.transactions.TransactionsFragment;

/** Restores FragmentManager state written before screens moved to feature packages. */
public final class ScreenFragmentFactory extends FragmentFactory {
    private static final String LEGACY_PACKAGE = "com.example.shareboxapp.ui.";

    @NonNull @Override
    public Fragment instantiate(@NonNull ClassLoader classLoader, @NonNull String className) {
        return super.instantiate(classLoader, currentClassName(className));
    }

    private static String currentClassName(String className) {
        switch (className) {
            case LEGACY_PACKAGE + "AuthPages$Splash":
                return SplashFragment.class.getName();
            case LEGACY_PACKAGE + "AuthPages$VerifyEmail":
                return VerifyEmailFragment.class.getName();
            case LEGACY_PACKAGE + "AuthPages$Auth":
                return AuthenticationFragment.class.getName();
            case LEGACY_PACKAGE + "CatalogPages$Home":
                return HomeFragment.class.getName();
            case LEGACY_PACKAGE + "CatalogPages$Explore":
                return ExploreFragment.class.getName();
            case LEGACY_PACKAGE + "CatalogPages$Detail":
                return ProductDetailFragment.class.getName();
            case LEGACY_PACKAGE + "CatalogPages$Wishlist":
                return WishlistFragment.class.getName();
            case LEGACY_PACKAGE + "CatalogPages$States":
            case LEGACY_PACKAGE + "catalog.ListingStatesFragment":
                return ExploreFragment.class.getName();
            case LEGACY_PACKAGE + "ChatPages$Inbox":
                return InboxFragment.class.getName();
            case LEGACY_PACKAGE + "ChatPages$Chat":
                return BoxChatFragment.class.getName();
            case LEGACY_PACKAGE + "ChatPages$Assistant":
                return AiChatFragment.class.getName();
            case LEGACY_PACKAGE + "ProfilePages$ProfilePage":
                return ProfileFragment.class.getName();
            case LEGACY_PACKAGE + "ProfilePages$Edit":
                return EditProfileFragment.class.getName();
            case LEGACY_PACKAGE + "ProfilePages$Listings":
                return MyListingsFragment.class.getName();
            case LEGACY_PACKAGE + "ProfilePages$Create":
                return ListingEditorFragment.class.getName();
            case LEGACY_PACKAGE + "ProfilePages$Finance":
                return FinanceFragment.class.getName();
            case LEGACY_PACKAGE + "ProfilePages$Notices":
                return NotificationsFragment.class.getName();
            case LEGACY_PACKAGE + "ProfilePages$Settings":
                return SettingsFragment.class.getName();
            case LEGACY_PACKAGE + "TransactionPages$Request":
            case LEGACY_PACKAGE + "transactions.RentalRequestFragment":
                return TransactionsFragment.class.getName();
            case LEGACY_PACKAGE + "TransactionPages$ListPage":
                return TransactionsFragment.class.getName();
            case LEGACY_PACKAGE + "TransactionPages$Detail":
                return TransactionDetailFragment.class.getName();
            case LEGACY_PACKAGE + "TransactionPages$Payment":
                return PaymentFragment.class.getName();
            default:
                return className;
        }
    }
}
