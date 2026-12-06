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
        page.addView(CheckBox(activity).apply { text="Shuffle songs"; isChecked=SpotifyAudio.shuffle(c); setOnCheckedChangeListener { _,value -> SpotifyAudio.setShuffle(c,value) } })
        shell.note(page,"Music uses the native Spotify app. Photos continue if music is unavailable. Down opens music controls during playback.")
        shell.heading(page,"Spotify account")
        shell.note(page,"To change accounts, sign into the desired account in the laptop browser. Prepare, run the pairing utility, finish, then confirm the account name shown here. The existing connection is not replaced until you confirm. Spotify may require reauthorization after six months.")
        button("1 · Prepare connection / change account") { run("Preparing connection…",{ SpotifyAudio.prepare(c) }) { pending=null; status.text="Ready for laptop pairing utility. Check the browser account." } }
        button("2 · Finish and verify Spotify account") { run("Checking account identity…",{ pending=SpotifyAudio.finishPair(c) }) { status.text="New account verified: ${pending?.name}. Select Confirm to use it, or Cancel to keep your current account." } }
        button("3 · Confirm verified account") {
            val next=pending
            if(next==null) status.text="No verified new account. Complete steps 1 and 2 first."
            else run("Saving ${next.name}…",{ SpotifyAudio.confirmPair(c,next) }) {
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
    private fun button(label: String, click: ()->Unit) { page.addView(Button(activity).apply { text=label; setOnClickListener { if(!busy) click() } }) }
    private fun run(message: String, work: ()->Unit, success: ()->Unit) {
        if (busy) return
        // Do not disable focused buttons: Android TV may move focus to category 1.
        busy=true; status.text=message
        SpotifyAudio.submit(work) { error ->
            if (activity.isDestroyed) return@submit
            busy=false
            if(error != null) { render(); status.text=error } else success()
        }
    }
    private fun render() {
        account.text=if(!SpotifyAudio.connected(c)) "Not connected" else SpotifyAudio.savedAccount(c)?.name ?: "Not verified — refresh"
        selection.text=SpotifyAudio.selected(c)?.name ?: "None selected"
        enabled.isChecked=SpotifyAudio.enabled(c)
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
