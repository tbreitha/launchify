# Launchify – home screen launcher with a news feed and Home Assistant

**Launchify** is an Android home screen launcher in the style of Nova Launcher: a free grid with half-cell
positioning, dock with several pages, folders, widgets, icon packs, gestures and notification badges. Swipe right from
the home screen to get a **news feed like Google Discover** (cards from the sources you pick, tap to read) and your
**Home Assistant dashboard**. Your Nova Launcher layout can be imported in one step.

| Home screen | News feed | Settings | Edit an icon |
| --- | --- | --- | --- |
| ![Home screen](docs/home.png) | ![News feed](docs/news.png) | ![Settings](docs/settings.png) | ![Edit](docs/edit.png) |

**Download:** [latest release](https://github.com/tbreitha/launchify/releases/latest) (`Launchify-<version>.apk`) ·
Sister projects: [Musify – internet radio for Android Auto](https://github.com/tbreitha/musify) ·
[Homeify – Home Assistant in Android Auto](https://github.com/tbreitha/homeify) ·
[Watchify – IPTV & Jellyfin for Android Auto](https://github.com/tbreitha/watchify-aa)

## About (English)

- **Home screen:** grid with columns/rows of your choice and an optional **subgrid** (half cells, like Nova), several
  pages, dock with up to three pages, search bar (top, above the dock or off), page dots, margins, lockable layout,
  new apps added automatically if you like.
- **Apps, folders, shortcuts:** drag and drop – icons make room like in Nova, drop an app onto the centre of another to
  make a folder, drag apps inside a folder to reorder or out onto the home screen, app shortcuts on long press
  (e.g. “new message”), pinned shortcuts such as a contact or ChatGPT voice mode. **Edit** name and icon: suggestions from
  every installed icon pack, a whole pack with search, or another app's icon.
- **Widgets:** add, configure, **resize with a frame and four handles**, move, “fill” (edge to edge) – overlapping
  allowed as in Nova. Shortcut widgets such as **direct dial / direct message** for contacts, also straight into the
  dock (long press a free dock slot); 1×1 widgets fit into the dock too.
- **Live wallpapers:** **3D starry sky**, **weather** (rain, snow, clouds, fog, thunderstorm, sun – from Open-Meteo or
  your Home Assistant), **landscape** by time of day, flowing **gradients**, **your own picture in 3D** (also animated
  GIFs) or a **video** loop – all with depth when you tilt the phone, paused while not visible. Pictures from the
  gallery, from a web address, from an online search (Wallhaven, safe for work) or Bing's pictures of the week, set as
  3D picture or as fixed wallpaper for home/lock screen.
- **Look:** icon packs (ADW/Nova format), **icon shape** for adaptive icons (circle, squircle, rounded square, square,
  teardrop), icon and label size, label font and shadow, dock background, drawer columns/opacity, hidden apps.
- **Gestures:** swipe up, swipe down, double tap and the home button can each open the app drawer, notifications,
  quick settings, lock the screen, recent apps, search, the news or Home Assistant page, or any app.
- **Notification badges:** dot or count on apps and folders.
- **News page:** about 40 sources (German news sites, tech, sport, business, science, regional, Google News topics)
  plus your own RSS/Atom feeds, topic chips, pull to refresh, articles open in a Custom Tab. Loads only when you open
  the page (at most every 15 minutes).
- **Home Assistant page:** your dashboard as a web page – address and login only, everything else comes from Home
  Assistant. Paused while you are not looking at it (no hidden battery drain).
- **Import from Nova Launcher** (`.novabackup`): grid, pages, dock, apps, folders, shortcuts, icon pack, icon shape,
  gestures and widgets. Own **backup/restore** as a JSON file.
- **Built-in updates from GitHub.** No account, no tracking.

*Keywords: Android launcher, Nova Launcher alternative, Google Discover alternative, news feed launcher, Home Assistant
launcher, icon pack, widgets, Jetpack Compose, Kotlin.*

---

## Deutsch

**Launchify** ist ein Startbildschirm (Launcher) für Android im Stil von Nova Launcher – mit **News-Feed wie Google
Discover** und **Home-Assistant-Dashboard** links neben dem Startbildschirm. Das Layout von Nova lässt sich mit einem
Schritt übernehmen.

| Gesten | Aktion wählen | Symbolform |
| --- | --- | --- |
| ![Gesten](docs/gestures.png) | ![Aktionen](docs/gesture-actions.png) | ![Symbolform](docs/icon-shapes.png) |

### Funktionen

- **Startbildschirm:** Spalten und Zeilen frei wählbar, **Feinraster** (halbe Zellen wie bei Nova), mehrere Seiten,
  Dock mit bis zu drei Seiten, Suchleiste (oben, über dem Dock oder aus), Seitenpunkte, Ränder, Layout sperren, neue
  Apps auf Wunsch automatisch hinzufügen.
- **Apps, Ordner, Verknüpfungen:** Verschieben per Halten und Ziehen – Symbole machen Platz wie bei Nova, App mittig auf
  App ergibt einen Ordner, im Ordner umsortieren oder herausziehen auf den Startbildschirm, App-Verknüpfungen
  beim langen Drücken, angeheftete Verknüpfungen (z. B. Kontakt, ChatGPT-Sprachmodus). **Bearbeiten** von Name und
  Symbol: Vorschläge aus allen installierten Symbolpaketen, ganzes Paket mit Suche oder das Symbol einer anderen App.
- **Widgets:** hinzufügen, einstellen, **Größe ändern mit Rahmen und vier Griffpunkten**, verschieben, „Füllung“ (bis
  an den Rand); Überlappen erlaubt wie in Nova. Verknüpfungs-Widgets wie **Direktwahl/Direktnachricht** für Kontakte,
  auch direkt ins Dock (lange auf einen freien Dock-Platz drücken); 1×1-Widgets passen ebenfalls ins Dock.
- **Live-Hintergründe:** **Sternenhimmel 3D**, **Wetter** (Regen, Schnee, Wolken, Nebel, Gewitter, Sonne – von Open-Meteo
  oder aus Home Assistant), **Landschaft** nach Tageszeit, fließende **Farbverläufe**, **eigenes Bild in 3D** (auch
  animierte GIFs) oder ein **Video** – alles mit Tiefenwirkung beim Kippen, pausiert, solange nicht sichtbar. Bilder aus
  der Galerie, von einer Adresse, aus der Online-Suche (Wallhaven, jugendfrei) oder die Bing-Bilder der Woche – als
  3D-Bild oder fest für Start- und Sperrbildschirm.
- **Aussehen:** Symbolpakete (ADW-/Nova-Format), **Symbolform** für adaptive Symbole (Kreis, Squircle, abgerundetes
  Quadrat, Quadrat, Tropfen), Größe von Symbolen und Schrift, Schriftart und Schatten, Dock-Hintergrund, Spalten und
  Deckkraft der App-Schublade, **Apps ausblenden**.
- **Gesten:** Nach oben/unten wischen, Doppeltippen und Home-Taste frei belegbar – App-Schublade, Benachrichtigungen,
  Schnelleinstellungen, Bildschirm sperren, letzte Apps, Suche, News- oder Home-Assistant-Seite oder eine beliebige App.
- **Benachrichtigungspunkte:** Punkt oder Zahl an Apps und Ordnern.
- **News-Seite:** rund 40 Quellen (Nachrichten, Technik, Sport, Wirtschaft, Wissen, Regionales, Google-News-Themen)
  und eigene RSS-/Atom-Feeds, Themen-Chips, zum Aktualisieren nach unten ziehen, Artikel öffnen sich im Browser-Tab.
  Lädt nur beim Öffnen der Seite (höchstens alle 15 Minuten).
- **Home-Assistant-Seite:** dein Dashboard als Webseite – nur Adresse und Anmeldung, alles andere kommt aus Home
  Assistant. Wird pausiert, solange sie nicht zu sehen ist (kein versteckter Akkuverbrauch). Seite wechseln mit einem
  waagerechten Wisch (nicht auf Schiebereglern).
- **Von Nova übernehmen** (`.novabackup`): Raster, Seiten, Dock, Apps, Ordner, Verknüpfungen, Symbolpaket, Symbolform,
  Gesten und Widgets. Eigene **Sicherung/Wiederherstellung** als JSON-Datei.
- **Updates von GitHub** direkt in der App (Einstellungen → Über & Updates).

### Einrichtung

1. APK installieren und Launchify öffnen, dann **„Als Standard festlegen“** (oder Android-Einstellungen → Apps →
   Standard-Apps → Startbildschirm-App).
2. Optional **Nova übernehmen:** in Nova *Einstellungen → Sichern & Wiederherstellen → Sichern*, dann in Launchify
   *Einstellungen → Sichern & Wiederherstellen → Nova-Sicherung importieren*. Widgets werden danach nacheinander neu
   angelegt – bei der Frage, ob Launchify Widgets erstellen darf, „Immer zulassen“ anhaken.
3. Für **Doppeltippen zum Sperren / letzte Apps** die Bedienungshilfe „Launchify“ einschalten, für
   **Benachrichtigungspunkte** den Zugriff auf Benachrichtigungen erlauben. Bei Apps, die nicht aus dem Play Store kommen,
   vorher in den App-Infos von Launchify über ⋮ **„Eingeschränkte Einstellungen zulassen“**.

### Hinweise

- Den echten **Google-Discover-Feed** kann kein selbst installierter Launcher mehr zeigen: Die Google-App lässt seit
  Version 17.83 nur noch System-Apps zu. Launchify bringt deshalb einen eigenen Feed aus frei wählbaren Quellen mit.
- Datenschutz: Launchify verschickt nichts an Dritte außer den Abrufen der gewählten Feeds, der Artikel-Vorschaubilder,
  der Quellen-Symbole (Google-Favicon-Dienst) und deiner Home-Assistant-Adresse.
- Bedienungshilfe und Benachrichtigungszugriff werden nur zum Sperren/für letzte Apps bzw. zum Zählen der
  Benachrichtigungen je App benutzt; Bildschirm- und Benachrichtigungsinhalte werden nicht gelesen.

### Selbst bauen

```
REV=<n> packaging/baue-apk.sh     # signierte APK nach out/ (Signaturschlüssel in ~/.android-keys)
```

Kotlin, Jetpack Compose, OkHttp, Coil, AndroidX Browser/WebKit.

## Lizenz

[GPL-3.0](LICENSE)
