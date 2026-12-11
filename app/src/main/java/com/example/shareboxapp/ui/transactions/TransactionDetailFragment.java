package com.example.shareboxapp.ui.transactions;

import com.example.shareboxapp.R;

public final class TransactionDetailFragment extends TransactionPage {
    public TransactionDetailFragment() { super(R.layout.screen_tx_detail); }

    @Override public void onStart() {
        super.onStart();
        vm.openRentalProgress(itemId());
        vm.loadTransactionRatings(itemId());
    }

    @Override public void onStop() {
        vm.closeRentalProgress(itemId());
        super.onStop();
    }

    @Override protected void render() { liveDetail(false); }
}
