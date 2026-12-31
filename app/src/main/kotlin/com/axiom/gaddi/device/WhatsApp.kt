package com.axiom.gaddi.device

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import com.axiom.gaddi.rules.ChatNumber

/** One person's chat: which WhatsApp, and the number with its country code. */
data class ChatTo(val app: String, val number: String)

/** Opens one person's chat with the message or file ready. GallaPay never presses send; the owner does that in WhatsApp. */
object WhatsApp {
    val APPS = mapOf("com.whatsapp" to "WhatsApp", "com.whatsapp.w4b" to "WhatsApp Business")
    fun here(c: Context): List<String> = APPS.keys.filter { try { c.packageManager.getPackageInfo(it, 0); true } catch (_: PackageManager.NameNotFoundException) { false } }
    private fun kept(c: Context) = c.getSharedPreferences("whatsapp", Context.MODE_PRIVATE)
    /** The app to use, or null when there is none, or there are two and the owner has not chosen yet. */
    fun app(c: Context): String? = here(c).let { l -> l.singleOrNull() ?: kept(c).getString("app", null)?.takeIf { it in l } }
    fun use(c: Context, app: String) = kept(c).edit().putString("app", app).apply()
    fun to(c: Context, phone: String?): ChatTo? = app(c)?.let { a -> ChatNumber.of(phone)?.let { ChatTo(a, it) } }
    /** WhatsApp's own documented link. Naming the app keeps it out of the browser. */
    fun text(text: String, to: ChatTo): Intent = Intent(Intent.ACTION_VIEW, Uri.Builder().scheme("https").authority("wa.me").appendPath(to.number).appendQueryParameter("text", text).build()).setPackage(to.app)
    fun parcel(u: Uri, type: String, text: String?): Intent = Intent(Intent.ACTION_SEND).setType(type).putExtra(Intent.EXTRA_STREAM, u).apply { text?.let { putExtra(Intent.EXTRA_TEXT, it) }; clipData = ClipData.newRawUri("", u) }.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    // shortcut: "jid" is how WhatsApp itself names a chat, but it is not documented. If an update stops reading it, WhatsApp shows its own contact list with the file still attached.
    fun file(u: Uri, type: String, text: String?, to: ChatTo): Intent = parcel(u, type, text).setPackage(to.app).putExtra("jid", "${to.number}@s.whatsapp.net")
}
