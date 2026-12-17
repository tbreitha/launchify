package de.koweco.launchify

import android.app.Activity
import android.content.pm.LauncherApps
import android.os.Bundle
import android.widget.Toast

/** Apps bitten den Startbildschirm, eine Verknüpfung anzulegen („Zum Startbildschirm hinzufügen“, z. B. Chrome, Kontakte). */
class PinShortcutActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Prefs.init(this); Layout.init(this); Apps.init(this)
        val la = getSystemService(LauncherApps::class.java)
        val req = runCatching { la.getPinItemRequest(intent) }.getOrNull()
        if (req != null && req.isValid && req.requestType == LauncherApps.PinItemRequest.REQUEST_TYPE_SHORTCUT) {
            val si = req.shortcutInfo
            if (si != null && runCatching { req.accept() }.getOrDefault(false)) {
                val label = (si.shortLabel ?: si.longLabel ?: "").toString()
                if (Layout.addShortcut(si.`package`, si.id, label, 0)) Toast.makeText(this, "„$label“ zum Startbildschirm hinzugefügt", Toast.LENGTH_SHORT).show()
                else Toast.makeText(this, "Kein freier Platz auf dem Startbildschirm", Toast.LENGTH_LONG).show()
            }
        }
        finish()
    }
}
