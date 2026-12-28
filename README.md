# NFD Budget

Ausgaben, Budget und WG-Kosten für Android, auch ohne Google (GrapheneOS). **Stand:** 0.2, frühe Version.

- Zeigt, wie viel du bis zum nächsten Lohn noch frei hast, auch pro Tag
- Kassenbons fotografieren: Die App liest jede Zeile und ordnet sie einer Kategorie zu. Aus Korrekturen lernt sie
- Ausgaben einsprechen, auch mehrere und gemischt Deutsch und Spanisch: „50.000 nafta, 12.500 Milch“. Dafür braucht es [NFD Voice](https://github.com/NFD-Joel/NFD-Voice), alles andere geht ohne
- Kategorien mit Unterkategorien und Limits, Auswertung über Monate
- WG: Kosten gleich oder mit festen Beträgen teilen, jedem eine Liste schicken, woher seine Kosten kommen (Deutsch, Spanisch, Englisch)
- Fixkosten, Raten, Sparziele, mehrere Konten, Sicherung in einen Ordner, Export als CSV

**Kein Internet.** Die App hat die Berechtigung dafür nicht, auch Bons werden nur auf dem Handy gelesen.

Texterkennung: [Tesseract](https://github.com/tesseract-ocr/tesseract) über [Tesseract4Android](https://github.com/adaptech-cz/Tesseract4Android), QR-Codes: [ZXing](https://github.com/zxing/zxing), beide Apache 2.0.

## Installieren

In [Obtainium](https://github.com/ImranR98/Obtainium) die Adresse dieses Repos eintragen: `https://github.com/NFD-Joel/NFD-Budget`

## Für Entwickler

Aufbau und Gestaltung stehen im [Profil der NFD-Apps](https://github.com/NFD-Joel/app-template/blob/main/NFD-APPS.md). Entwickelt wird auf `dev`, jeder Push auf `main` ist ein Release. Alle Namen, Beträge und Bons in den Tests sind erfunden.
