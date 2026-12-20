# Sucher – Android

Eine Kamera-App, die im Live-Bild das stärkste Motiv findet.

1. **✦ antippen:** Sucher scannt die Szene und legt einen gelben Rahmen auf das beste Motiv. Oben stehen weitere Vorschläge.
2. **Rahmen anpassen:** verschieben, an der Ecke ziehen oder mit zwei Fingern skalieren. Beim Loslassen fixiert er sich.
3. **Ausrichten:** Richte das gelbe **+** auf die Mitte des Rahmens. Sucher zoomt dann automatisch hinein, das **+** wird grün.
4. **Auslöser:** Das Foto wird genau auf den Rahmen zugeschnitten.
5. **Bearbeiten:** Looks, Anpassen, Effekte (Körnung, Glühen, Lichtleck, Datumsstempel) und Rahmen, mit Rückgängig. **Sichern** legt das Bild in der Galerie unter *Bilder/Sucher* ab, **Teilen** öffnet das Teilen-Menü.

Über das Galerie-Symbol unten links kannst du auch ein vorhandenes Foto öffnen.

## Bildanalyse

- **Offline (Standard):** Die Vorschläge entstehen direkt auf dem Handy, aus Kanten, Farben und der Drittel-Regel.
- **Mit Claude:** Unter dem Regler-Symbol oben links die Bildanalyse einschalten und einen eigenen Anthropic-API-Schlüssel eintragen (console.anthropic.com). Die Nutzung wird über dein API-Konto abgerechnet. Der Schlüssel bleibt nur auf dem Gerät.

## Bauen

Jeder Push auf `main` baut die App mit GitHub Actions. Die fertige Datei liegt danach unter **Releases → „Sucher – neueste Version“ → Sucher.apk**.

Installieren auf dem Handy: `Sucher.apk` herunterladen und öffnen. Beim ersten Mal fragt Android, ob dein Browser Apps installieren darf. Das einmal erlauben.

Lokal geht es auch mit Android Studio: Projekt öffnen, dann auf „Run“ tippen. Voraussetzung ist Android 10 oder neuer.

---

# Tagwerk – Android

Routinen und Termine mit Erinnerungen und Kalender.

- **Heute:** Fortschritt des Tages, heutige Routinen und Termine zum Abhaken, Serien („5 Tage in Folge“), die nächsten 7 Tage und offene Aufgaben.
- **Kalender:** Monatsansicht. Ein grüner Ring zeigt, wie viel du an einem Tag geschafft hast, ein gelber Punkt steht für einen Termin. Tippe auf einen Tag für Details oder einen neuen Termin.
- **Routinen:** z. B. Gym (Mo, Mi, Fr · 18:00) oder Lernen (täglich · 19:00), mit Kategorie, Wochentagen, Erinnerungszeit und Notiz. Vorlagen helfen beim Start.
- **Erinnerungen:** kommen pünktlich als Benachrichtigung, auch nach einem Neustart. Mit „Erledigt“ hakst du direkt in der Benachrichtigung ab. Termine lassen sich zusätzlich in die Kalender-App übernehmen.

Die fertige Datei liegt unter **Releases → „Tagwerk – neueste Version“ → Tagwerk.apk**.
