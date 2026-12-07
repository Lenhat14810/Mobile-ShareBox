package com.example.shareboxapp.ui.transactions;

import com.example.shareboxapp.R;

public final class PaymentFragment extends TransactionPage {
    public PaymentFragment() { super(R.layout.screen_payment); }

    @Override protected void render() { liveDetail(true); }
}
