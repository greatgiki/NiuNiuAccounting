package com.example.localledger.notification

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import com.example.localledger.MainActivity

/**
 * Direct activity target for "待补金额" notifications so Android 12+ does not block
 * launching the original WeChat/Alipay bill (unlike a BroadcastReceiver trampoline).
 */
class OpenSourceBillActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val key = intent.getStringExtra(EXTRA_SBN_KEY).orEmpty()
        val draftId = intent.getStringExtra(EXTRA_DRAFT_ID).orEmpty()
        if (!SourceBillIntents.send(key, draftId)) {
            startActivity(
                Intent(this, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                    putExtra(MainActivity.EXTRA_OPEN_DRAFTS, true)
                },
            )
        }
        finish()
    }

    companion object {
        const val EXTRA_DRAFT_ID = "draft_id"
        const val EXTRA_SBN_KEY = "sbn_key"
    }
}
