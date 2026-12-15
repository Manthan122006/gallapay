package com.axiom.gaddi

import android.os.Bundle
import android.widget.TextView

class FakeUpiActivity : android.app.Activity() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        setContentView(TextView(this).apply { textSize = 20f; setPadding(48, 160, 48, 48); text = "TEST UPI APP (NOT REAL)\n\nPayee: ${intent.data?.getQueryParameter("pn")}\nAddress: ${intent.data?.getQueryParameter("pa")}\nAmount: ₹${intent.data?.getQueryParameter("am")}\n\nNo money moves here. Press Back to return to Gaddi." })
    }
}
