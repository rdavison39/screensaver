package ca.thedavisons.screensaver

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

/** Calendar-month estimate, not a guarantee of Spotify authorization validity. */
internal object SpotifyRenewal {
    private fun format()=SimpleDateFormat("yyyy-MM-dd",Locale.US).apply { isLenient=false; timeZone=TimeZone.getTimeZone("UTC") }
    fun today():String=format().format(java.util.Date())
    fun estimatedExpiry(date:String):String {
        val f=format(); val c=Calendar.getInstance(TimeZone.getTimeZone("UTC")); c.time=f.parse(date)!!; c.add(Calendar.MONTH,6); return f.format(c.time)
    }
    fun warning(date:String,now:String=today()):String? {
        val f=format(); val expiry=estimatedExpiry(date); val days=(f.parse(expiry)!!.time-f.parse(now)!!.time)/86400000
        return when { days<=0 -> "Estimated Spotify renewal date reached ($expiry). Open Settings to renew."; days<=7 -> "Spotify renewal estimated within $days days ($expiry)."; days<=30 -> "Spotify renewal estimated in $days days ($expiry)."; else -> null }
    }
}
