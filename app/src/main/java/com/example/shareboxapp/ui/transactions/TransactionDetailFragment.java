package com.example.shareboxapp.ui.transactions;

import com.example.shareboxapp.R;

public final class TransactionDetailFragment extends TransactionPage {
    public TransactionDetailFragment() { super(R.layout.screen_tx_detail); }

    @Override protected void render() { liveDetail(false); }
}
