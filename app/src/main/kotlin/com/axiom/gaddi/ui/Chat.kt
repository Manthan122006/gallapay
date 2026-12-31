package com.axiom.gaddi.ui

import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.axiom.gaddi.R
import com.axiom.gaddi.data.Mode
import com.axiom.gaddi.data.Party
import com.axiom.gaddi.data.PartyType
import com.axiom.gaddi.data.Repo
import com.axiom.gaddi.device.*
import com.axiom.gaddi.rules.ChatNumber

/** Sends to one saved person. With a mobile number and WhatsApp on the phone it opens their chat at once; otherwise it asks once, and remembers. */
@Stable class Chat(private val c: Context, internal val vm: BaseVm, internal val repo: Repo) {
    internal var ask by mutableStateOf<Pair<Party, suspend (ChatTo?) -> Unit>?>(null)
    /** [send] gets the chat to open, or null to offer every app. */
    fun to(id: String, send: suspend (ChatTo?) -> Unit) = vm.act { val p = repo.dao.partyNow(id) ?: error("This person is no longer in the khata."); val t = WhatsApp.to(c, p.phone); if (t != null) send(t) else ask = p to send }
}

@Composable fun rememberChat(vm: BaseVm, repo: Repo): Chat { val c = LocalContext.current; val a = LocalActivity.current; val chat = remember(vm, repo) { Chat(c, vm, repo) }
    chat.ask?.let { (p, send) -> Sheet(p.name, { chat.ask = null }) { val apps = remember { WhatsApp.here(c) }; var app by remember { mutableStateOf(WhatsApp.app(c)) }; val old = ChatNumber.of(p.phone); var phone by remember { mutableStateOf("") }
        if (apps.isEmpty()) Text("WhatsApp is not on this phone.") else {
            if (old == null) { Text(if (Mode.isPractice(c)) "Demo people have made-up numbers. Type your own WhatsApp number to try it." else if (p.phone == null) "No number is saved for ${p.name}." else "The saved number, ${p.phone}, is not a mobile number.")
                Entry("WhatsApp number", phone, { phone = it }, number = true, error = phone.length >= 10 && ChatNumber.of(phone) == null, hint = if (p.type == PartyType.SUPPLIER) "Also used to verify bank account changes. Enter a number you trust." else "Saved for next time.") }
            if (apps.size > 1) { Soft("Which one do you use for business?"); Chips(apps, app, { WhatsApp.APPS.getValue(it) }) { app = it } }
            Problem(vm.problem)
            Main("Open their chat", color = Ink.Pay, icon = R.drawable.ic_forum, enabled = app != null && (old ?: ChatNumber.of(phone)) != null && !vm.busy) { vm.act {
                // The saved number is what proves an account change, so replacing one needs the owner, as on the edit sheet.
                if (old == null) { if (p.phone != null) Gate.owner(a, tr("Change saved number"), p.name); repo.savePhone(p.id, phone) }
                WhatsApp.use(c, app!!); chat.ask = null; send(ChatTo(app!!, old ?: ChatNumber.of(phone)!!)) } }
        }
        Second("Send another way", icon = R.drawable.ic_share, enabled = !vm.busy) { vm.act { chat.ask = null; send(null) } }
    } }
    return chat
}

/** The button, with the number under it so a wrong one is noticed before anything opens. */
@Composable fun ToPerson(text: String, id: String, chat: Chat, modifier: Modifier = Modifier, first: Boolean = true, send: suspend (ChatTo?) -> Unit) = Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
    val p by remember(id) { chat.repo.dao.party(id) }.collectAsStateWithLifecycle(null)
    if (first) Main(text, color = Ink.Pay, icon = R.drawable.ic_forum, enabled = !chat.vm.busy) { chat.to(id, send) } else Second(text, Modifier.fillMaxWidth(), color = Ink.Pay, icon = R.drawable.ic_forum, enabled = !chat.vm.busy) { chat.to(id, send) }
    p?.party?.let { Soft(ChatNumber.of(it.phone)?.let { n -> "WhatsApp ${ChatNumber.show(n)}" } ?: "GallaPay will ask for their number once") }
}
@Composable fun OtherWay(vm: BaseVm, modifier: Modifier = Modifier, send: suspend () -> Unit) = TextButton({ vm.act { send() } }, modifier, enabled = !vm.busy) { Text("Send another way") }
