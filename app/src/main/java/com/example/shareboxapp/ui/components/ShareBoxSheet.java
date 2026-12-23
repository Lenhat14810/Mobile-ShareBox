package com.example.shareboxapp.ui.components;

import android.graphics.Color;
import android.view.View;
import android.widget.LinearLayout;
import androidx.core.view.ViewCompat;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.DefaultLifecycleObserver;
import androidx.lifecycle.LifecycleOwner;
import androidx.annotation.NonNull;
import com.example.shareboxapp.databinding.SheetShareboxBinding;
import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;

public final class ShareBoxSheet extends BottomSheetDialog {
    private final SheetShareboxBinding binding;

    public ShareBoxSheet(Fragment page, int title) {
        super(page.requireContext());
        binding = SheetShareboxBinding.inflate(page.getLayoutInflater());
        setContentView(binding.getRoot());
        ViewCompat.setAccessibilityPaneTitle(binding.getRoot(), page.getString(title));
        setCanceledOnTouchOutside(true);
        getBehavior().setSkipCollapsed(true);
        getBehavior().setState(BottomSheetBehavior.STATE_EXPANDED);
        View container = findViewById(com.google.android.material.R.id.design_bottom_sheet);
        if (container != null) {
            container.post(() -> container.setBackgroundColor(Color.TRANSPARENT));
        }
        LifecycleOwner owner = page.getViewLifecycleOwner();
        DefaultLifecycleObserver observer = new DefaultLifecycleObserver() {
            @Override public void onDestroy(@NonNull LifecycleOwner owner) { dismiss(); }
        };
        owner.getLifecycle().addObserver(observer);
        setOnDismissListener(d -> owner.getLifecycle().removeObserver(observer));
    }

    public LinearLayout body() { return binding.sheetBody; }

    public void clearPage(CharSequence title) {
        binding.sheetBody.removeAllViews();
        binding.sheetScroll.scrollTo(0, 0);
        ViewCompat.setAccessibilityPaneTitle(binding.getRoot(), title);
    }
}
