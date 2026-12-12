package ca.thedavisons.screensaver

import android.text.Editable
import android.text.TextWatcher
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AlertDialog

/** TV settings; all remote queries and credential changes run on the Spotify worker. */
internal class SpotifyMusicSettings(private val activity: MainActivity, private val shell: TvSettingsShell, private val page: LinearLayout) {
    private val c = activity.applicationContext
    private var playlists = emptyList<SpotifyPlaylist>()
    private var devices = emptyList<SpotifyDevice>()
    private var pending: SpotifyAccount? = null
    private var busy = false
    private var loaded = false
    private val account: TextView
    private val status: TextView
    private val selection: TextView
    private val deviceStatus: TextView
    private val count: TextView
    private val search: EditText
    private val enabled: CheckBox
    private val shuffled: CheckBox
    private val phoneHandler=android.os.Handler(android.os.Looper.getMainLooper())
    private var phoneGeneration=0
    private val rows = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
    private val deviceRows = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
    init {
        val cards = shell.metricRow(page)
        account = shell.metric(cards,"Connected Spotify account")
        selection = shell.metric(cards,"Selected playlist")
        status = shell.note(page,"Ready")
        shell.heading(page,"♫  Background music")
        enabled=CheckBox(activity).apply { text="Play music automatically when ScreenSaver starts"; isChecked=SpotifyAudio.enabled(c); setOnCheckedChangeListener { _, value -> SpotifyAudio.setEnabled(c,value) } }
        page.addView(enabled)
        shuffled=CheckBox(activity).apply { text="Shuffle songs"; isChecked=SpotifyAudio.shuffle(c); setOnCheckedChangeListener { _,value -> SpotifyAudio.setShuffle(c,value) } }; page.addView(shuffled)
        shell.note(page,"Music uses the native Spotify app. Photos continue if music is unavailable. Down opens music controls during playback.")
        shell.heading(page,"Music startup volume")
        addVolumeSettings()
        shell.heading(page,"Spotify account")
        button("Switch saved account") { val accounts=SpotifyAudio.accounts(c); if(accounts.isEmpty()) { status.text="No saved accounts." } else AlertDialog.Builder(activity).setTitle("Switch Spotify account").setItems(accounts.map { it.name }.toTypedArray()) { _,i ->
            run("Switching account…",{ SpotifyAudio.switchAccount(c,accounts[i].id); playlists=emptyList(); devices=emptyList() }) { loaded=false; render(); refresh() }
        }.show() }
        button("Add or renew account with phone") { phonePair() }
        button("Phone authorization relay status") {
            if(!SpotifyAudio.relayProvisioned(c)) showInfo("Phone authorization relay", "Relay key missing. Run the secure TV provisioning script.")
            else {
                val dialog=AlertDialog.Builder(activity).setTitle("Phone authorization relay").setMessage("Checking secure connection…").setPositiveButton("Close",null).show()
                run("Checking relay…",{ SpotifyAudio.checkRelay(c) }) { if(dialog.isShowing) dialog.setMessage("Relay reachable and authenticated. Checked ${java.text.DateFormat.getDateTimeInstance().format(java.util.Date())}.") }
                // Display errors on the visible dialog as well as the status row.
                activeStatusDialog=dialog
                dialog.setOnDismissListener { if(activeStatusDialog===dialog) activeStatusDialog=null }
            }
        }
        button("Authorization renewal status") { showInfo("Authorization renewal status", SpotifyAudio.renewalSummary(c)) }
        button("Configure email renewal reminders") { configureReminders() }
        button("Send test renewal reminder") {
            val a=SpotifyAudio.savedAccount(c); val mail=InteractiveSettings.mail(c)
            if(a==null || mail==null) showInfo("Test renewal reminder","Configure Spotify and photo email first.")
            else run("Sending test reminder…",{ kotlinx.coroutines.runBlocking { PhotoMailer(mail).testReminder(a.id) } }) { showInfo("Test renewal reminder","Test request completed; check recipient inboxes.") }
        }
        shell.note(page,"To change accounts, sign into the desired account in the laptop browser. Prepare, run the pairing utility, finish, then confirm the account name shown here. The existing connection is not replaced until you confirm. Spotify may require reauthorization after six months.")
        button("1 · Prepare connection / change account") { run("Preparing connection…",{ SpotifyAudio.prepare(c) }) { pending=null; status.text="Ready for laptop pairing utility. Check the browser account." } }
        button("2 · Finish and verify Spotify account") { run("Checking account identity…",{ pending=SpotifyAudio.finishPair(c) }) { status.text="New account verified: ${pending?.name}. Select Confirm to use it, or Cancel to keep your current account." } }
        button("3 · Confirm verified account") {
            val next=pending
            if(next==null) status.text="No verified new account. Complete steps 1 and 2 first."
            else run("Saving ${next.name}…",{ SpotifyAudio.confirmPair(c,next); SpotifyAudio.syncReminderDate(c) }) {
                pending=null; playlists=emptyList(); devices=emptyList(); loaded=false; render(); refresh()
            }
        }
        button("Cancel account change") { run("Cancelling…",{ SpotifyAudio.cancelPair(c) }) { pending=null; status.text="Account change cancelled. Existing connection unchanged." } }
        button("Disconnect Spotify account") {
            AlertDialog.Builder(activity).setTitle("Disconnect Spotify?").setMessage("Remove the saved connection and playlist from ScreenSaver. This will not change your Spotify subscription or library.")
                .setNegativeButton("Cancel",null).setPositiveButton("Disconnect") { _,_ -> run("Disconnecting…",{ SpotifyAudio.disconnect(c) }) { pending=null; playlists=emptyList(); devices=emptyList(); loaded=false; render(); status.text="Disconnected. Pair a Spotify account to use music." } }.show()
        }
        button("Refresh account, playlists and devices") { refresh() }
        shell.heading(page,"Connection and TV")
        deviceStatus=shell.note(page,"")
        shell.note(page,"Select your Sony TV from the discovered devices. Devices with duplicate names or without remote control cannot be selected. The device name is remembered; Spotify device IDs may change.")
        button("Open native Spotify to switch TV account") { openNativeSpotify() }
        button("Refresh available devices") { run("Discovering Spotify devices…",{ SpotifyAudio.profile(c); devices=SpotifyAudio.devices(c) }) { render(); status.text="Device discovery complete." } }
        page.addView(deviceRows)
        shell.heading(page,"Choose a Spotify playlist")
        button("Refresh all playlists") { refresh() }
        search=EditText(activity).apply { isSingleLine=true; hint="Search playlists (optional)" }
        page.addView(search)
        count=shell.note(page,"Refresh to retrieve playlists.")
        page.addView(rows)
        shell.note(page,"Shows every playlist Spotify returns for this account. Recently played and recommended collections may not be saved playlists. If something is missing, check Your Library in Spotify and refresh.")
        search.addTextChangedListener(object: TextWatcher {
            override fun beforeTextChanged(s: CharSequence?,start:Int,count:Int,after:Int) {}
            override fun onTextChanged(s:CharSequence?,start:Int,before:Int,count:Int) { shell.preservePage { renderRows() } }
            override fun afterTextChanged(s:Editable?) {}
        })
        render()
    }
    private fun addVolumeSettings() {
        var policy=StartupVolumeSettings.read(c)
        val summary=shell.note(page,"")
        fun describe() { summary.text="${policy.mode.label} · Relative ${policy.relative}% · Fixed ${policy.fixed}% · Startup limit ${policy.maximum}%" }
        fun save(next:StartupVolumePolicy) { policy=next; StartupVolumeSettings.save(c,next); describe() }
        button("Startup volume mode") {
            val modes=StartupVolumeMode.values()
            AlertDialog.Builder(activity).setTitle("Startup volume mode").setSingleChoiceItems(modes.map { it.label }.toTypedArray(),policy.mode.ordinal) { dialog,i -> save(policy.copy(mode=modes[i])); dialog.dismiss() }.setNegativeButton("Cancel",null).show()
        }
        fun choose(label:String, values:List<Int>, current:Int, apply:(Int)->Unit) {
            AlertDialog.Builder(activity).setTitle(label).setSingleChoiceItems(values.map { "$it%" }.toTypedArray(),values.indexOf(current)) { dialog,i -> apply(values[i]); dialog.dismiss() }.setNegativeButton("Cancel",null).show()
        }
        button("Relative volume") { choose("Percentage of TV volume",(10..100 step 5).toList(),policy.relative) { save(policy.copy(relative=it)) } }
        button("Fixed startup volume") { choose("Fixed startup volume",(0..100 step 5).toList(),policy.fixed) { save(policy.copy(fixed=it)) } }
        button("Maximum startup volume") { choose("Maximum startup volume",(5..100 step 5).toList(),policy.maximum) { save(policy.copy(maximum=it)) } }
        val fadeBox=CheckBox(activity).apply { text="Fade in over 5 seconds"; isChecked=policy.fade; setOnCheckedChangeListener { _,v -> save(policy.copy(fade=v)) } }; page.addView(fadeBox)
        val muteBox=CheckBox(activity).apply { text="Respect TV mute at startup"; isChecked=policy.respectMute; setOnCheckedChangeListener { _,v -> save(policy.copy(respectMute=v)) } }; page.addView(muteBox)
        button("Reset recommended volume settings") { save(StartupVolumePolicy()); fadeBox.isChecked=policy.fade; muteBox.isChecked=policy.respectMute }
        shell.note(page,"The limit applies only at startup. Your remote takes priority during fade-in. TV volume is restored after music stops when safe. Settings apply to the next music session.")
        describe()
    }
    private var activeStatusDialog:AlertDialog?=null
    private fun showInfo(title:String,message:String) {
        AlertDialog.Builder(activity).setTitle(title).setMessage(message).setPositiveButton("OK",null).show()
    }
    private fun openNativeSpotify() {
        val name=SpotifyAudio.savedAccount(c)?.name ?: "the selected account"
        AlertDialog.Builder(activity).setTitle("Switch TV Spotify account").setMessage("Sign into $name in the native Spotify TV app. Then return to ScreenSaver, refresh available devices and start the slideshow. Your saved playlist is preserved.")
            .setNegativeButton("Cancel",null).setPositiveButton("Open Spotify") { _,_ ->
                try { activity.startActivity(android.content.Intent(android.content.Intent.ACTION_MAIN).addCategory(android.content.Intent.CATEGORY_LEANBACK_LAUNCHER).setPackage("com.spotify.tv.android")) }
                catch (_:Exception) { showInfo("Open Spotify","Open the native Spotify app from the TV Home screen, switch accounts, then return here.") }
            }.show()
    }
    fun beginPhoneFromOverlay() {
        if(busy) { phoneHandler.postDelayed({ if(!activity.isDestroyed) beginPhoneFromOverlay() },300); return }
        phonePair()
    }
    private fun phonePair() {
        val generation=++phoneGeneration; var url=""
        run("Preparing secure phone authorization…",{ url=SpotifyAudio.preparePhone(c) }) {
            if(activity.isDestroyed || generation!=phoneGeneration) return@run
            val matrix=com.google.zxing.qrcode.QRCodeWriter().encode(url,com.google.zxing.BarcodeFormat.QR_CODE,480,480)
            val image=android.graphics.Bitmap.createBitmap(480,480,android.graphics.Bitmap.Config.ARGB_8888)
            for(y in 0 until 480) for(x in 0 until 480) image.setPixel(x,y,if(matrix[x,y]) android.graphics.Color.BLACK else android.graphics.Color.WHITE)
            val view=android.widget.ImageView(activity).apply { setImageBitmap(image); contentDescription="Scan with phone camera to authorize Spotify"; adjustViewBounds=true; maxHeight=480 }
            val dialog=AlertDialog.Builder(activity).setTitle("Scan with your phone · Spotify").setView(view).setNegativeButton("Cancel",null).create()
            var complete=false
            dialog.setOnDismissListener { if(!complete) { phoneGeneration++; SpotifyAudio.submit({ SpotifyAudio.cancelPhone(c) }) } }
            dialog.show()
            fun poll() {
                if(activity.isDestroyed || !dialog.isShowing || generation!=phoneGeneration) return
                var found:SpotifyAccount?=null
                SpotifyAudio.submit({ found=SpotifyAudio.pollPhone(c) }) { error ->
                    if(activity.isDestroyed || !dialog.isShowing || generation!=phoneGeneration) return@submit
                    if(error!=null) { status.text=error; dialog.dismiss() }
                    else if(found==null) phoneHandler.postDelayed({ poll() },2000)
                    else { complete=true; dialog.dismiss(); val a=found!!; pending=a
                        AlertDialog.Builder(activity).setTitle("Verified Spotify account").setMessage("Use ${a.name}? Other saved accounts are retained.").setNegativeButton("Cancel") { _,_ -> SpotifyAudio.submit({SpotifyAudio.cancelPair(c)}) }.setPositiveButton("Confirm") { _,_ ->
                            run("Saving account…",{ SpotifyAudio.confirmPair(c,a); SpotifyAudio.syncReminderDate(c) }) { pending=null; playlists=emptyList(); devices=emptyList(); loaded=false; render(); refresh() }
                        }.show()
                    }
                }
            }
            poll()
        }
    }
    private fun configureReminders() {
        val account=SpotifyAudio.savedAccount(c); val date=SpotifyAudio.authorizationDate(c); val mail=InteractiveSettings.mail(c)
        if(account==null || date==null || mail==null) {
            showInfo("Configure renewal reminders", when { account==null -> "Add a Spotify account first."; date==null -> "The original authorization date is unknown. Add or renew this account with your phone to establish the date, then configure reminders."; else -> "Configure photo email in Remote & email first." }); return
        }
        var people=emptyList<MailRecipient>(); var existing=emptySet<String>()
        run("Loading reminder recipients…",{ kotlinx.coroutines.runBlocking { val m=PhotoMailer(mail); people=m.recipients(); existing=m.reminderRecipients(account.id) } }) {
            val checked=BooleanArray(people.size) { people[it].id in existing }
            AlertDialog.Builder(activity).setTitle("Renewal reminders for ${account.name} · 30 days / 7 days / due").setMultiChoiceItems(people.map { it.name }.toTypedArray(),checked) { _,i,v -> checked[i]=v }
                .setNegativeButton("Cancel",null).setPositiveButton("Save") { _,_ -> val ids=people.filterIndexed { i,_ -> checked[i] }.map { it.id }
                    run("Saving reminders…",{ kotlinx.coroutines.runBlocking { PhotoMailer(mail).saveReminder(account,date,ids) } }) { showInfo("Renewal reminders",if(ids.isEmpty()) "Reminders disabled." else "Renewal reminders saved. Warnings at 30 days, 7 days and estimated expiry.") }
                }.show()
        }
    }
    fun onSelected() { if(!loaded && !busy && pending==null && SpotifyAudio.connected(c)) refresh() }
    private fun refresh() {
        if(!SpotifyAudio.connected(c)) { status.text="Not connected. Prepare a Spotify connection first."; return }
        run("Verifying account and loading playlists…",{
            val old=SpotifyAudio.savedAccount(c)
            val verified=SpotifyAudio.profile(c)
            if(old!=null && old.id!=verified.id) { playlists=emptyList(); devices=emptyList() }
            playlists=SpotifyAudio.playlists(c); SpotifyAudio.validateSelection(c,playlists)
            devices=SpotifyAudio.devices(c)
        }) { loaded=true; render(); status.text="Verified account: ${SpotifyAudio.savedAccount(c)?.name}. ${SpotifyAudio.lastPlaylistDiscovery}." }
    }
    private fun button(label: String, click: ()->Unit) { page.addView(Button(activity).apply { text=label; setOnClickListener { if(!busy) click() else showInfo("Spotify is busy","A request is in progress. Please try again after it completes.") } }) }
    private fun run(message: String, work: ()->Unit, success: ()->Unit) {
        if (busy) return
        // Do not disable focused buttons: Android TV may move focus to category 1.
        busy=true; status.text=message
        SpotifyAudio.submit(work) { error ->
            if (activity.isDestroyed) return@submit
            busy=false
            if(error != null) { render(); status.text=error; val dialog=activeStatusDialog; if(dialog?.isShowing==true) dialog.setMessage(error) else showInfo("Spotify request failed",error) } else success()
        }
    }
    private fun render() {
        account.text=if(!SpotifyAudio.connected(c)) "Not connected" else SpotifyAudio.savedAccount(c)?.name ?: "Not verified — refresh"
        selection.text=SpotifyAudio.selected(c)?.name ?: "None selected"
        enabled.isChecked=SpotifyAudio.enabled(c)
        shuffled.isChecked=SpotifyAudio.shuffle(c)
        deviceStatus.text="Selected device: ${SpotifyAudio.deviceName(c)}\n${if(devices.isEmpty()) "Refresh to discover devices." else SpotifyRules.targetError(devices,SpotifyAudio.deviceName(c))}"
        shell.preservePage { renderDevices(); renderRows() }
    }
    private fun renderDevices() {
        // Reuse unchanged rows so focus and scroll are not disturbed by refresh.
        val selected=SpotifyAudio.deviceName(c)
        val labels=devices.map { d -> "${if(d.name==selected) "✓  " else ""}${d.name} · ${d.type}${if(d.active) " · Active" else ""}${if(!SpotifyRules.eligible(d)) " · Unavailable" else if(SpotifyRules.target(devices,d.name)==null) " · Duplicate name" else ""}" }
        if(deviceRows.childCount==labels.size && labels.indices.all { (deviceRows.getChildAt(it) as Button).text.toString()==labels[it] }) return
        val focused=(deviceRows.findFocus() as? Button)?.tag as? String
        deviceRows.removeAllViews()
        devices.forEachIndexed { i,d ->
            val b=Button(activity).apply { text=labels[i]; tag=d.name; isSelected=d.name==selected; setOnClickListener {
                if(!busy) { if(SpotifyRules.target(devices,d.name)==null) status.text=SpotifyRules.targetError(devices,d.name)
                    else { SpotifyAudio.setDeviceName(c,d.name); deviceStatus.text="Selected device: ${d.name}\nTV available"; status.text="Device selection saved."; shell.preservePage { renderDevices() } } }
            } }
            deviceRows.addView(b); shell.style(b); if(focused==d.name && shell.selectedCategory()==7) b.requestFocus()
        }
    }
    private fun renderRows() {
        val visible=SpotifyRules.filter(playlists,search.text.toString()); count.text="${visible.size} of ${playlists.size} playlists · ${SpotifyAudio.lastPlaylistDiscovery}"
        val selected=SpotifyAudio.selected(c)?.id
        val labels=visible.map { p -> if(p.id==selected) "✓  ${p.name}" else p.name }
        if(rows.childCount==labels.size && labels.indices.all { (rows.getChildAt(it) as Button).text.toString()==labels[it] && rows.getChildAt(it).tag==visible[it].id }) return
        val focused=(rows.findFocus() as? Button)?.tag as? String
        rows.removeAllViews()
        visible.forEachIndexed { i,p ->
            val b=Button(activity).apply { text=labels[i]; tag=p.id; isSelected=p.id==selected; setOnClickListener {
                if(!busy) { SpotifyAudio.select(c,p); selection.text=p.name
                    for(j in 0 until rows.childCount) { val child=rows.getChildAt(j) as Button; val item=visible[j]; child.isSelected=item.id==p.id; child.text=if(child.isSelected) "✓  ${item.name}" else item.name } }
            } }; rows.addView(b); shell.style(b); if(focused==p.id && shell.selectedCategory()==7) b.requestFocus()
        }
    }
}
