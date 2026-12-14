package com.example.shareboxapp.ui.transactions;

import com.example.shareboxapp.R;

public final class PaymentFragment extends TransactionPage {
    public PaymentFragment() { super(R.layout.screen_payment); }

    @Override public void onStart() {
        super.onStart();
        vm.openRentalProgress(itemId());
    }

    @Override public void onStop() {
        vm.closeRentalProgress(itemId());
        super.onStop();
    }

    @Override protected void render() { liveDetail(true); }
}
