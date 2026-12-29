# SugarWear als Datenquelle

SugarWear hält die Messwerte auf der Uhr. Sugarlicious Wear liest bei aktivierter Quelle den bestehenden Provider `content://app.sugarwear.readings` mit der Signaturberechtigung `app.sugarwear.permission.READ_G7_DATA`. Beide Wear-Apps benötigen dieselbe Signatur. Sugarlicious auf der Uhr und dem Smartphone benötigen dieselbe Paket-ID und Signatur für die Wear Data Layer. Die Funktion ist standardmäßig deaktiviert.

Die App beobachtet die Änderungen des Providers, prüft Sensor und Sitzung vor und nach dem Lesen und überträgt einen begrenzten Verlauf mit dem letzten gültigen Live-Wert. Backfill dient ausschließlich dem Verlauf. Die Wear Data Layer hält den letzten Stand bei Verbindungsunterbrechungen vor. Eine neue Aktivierung erzeugt eine neue Kennung und verwirft verspätete Lieferungen aus früheren Aktivierungen.

Die mobile Quellenauswahl bevorzugt gültige Telefonwerte bis 15 Minuten. Der vorhandene Resolver nutzt bei Ausfall frische Uhrwerte bis 12 Minuten und verlangt zwei unterschiedliche frische Telefonwerte zur Rückkehr. Die Quelle `SUGARWEAR` bleibt von alten `DEXCOM_G7_WATCH`-Einträgen getrennt.

## AndroidAPS-Empfang

Unter Datenquellen › SugarWear lässt sich die Weitergabe separat aktivieren. Nur aktuelle kanonische SugarWear-Messwerte werden an den expliziten Empfänger gesendet. Das Abschalten der Quelle deaktiviert die Weitergabe. Die App begrenzt die Auslieferung auf einen Versand pro Messzeitpunkt. Ein Broadcast ist keine Empfangsbestätigung.

AndroidAPS muss mit derselben Signatur gebaut sein und folgende Manifest-Einträge ergänzen. Sugarlicious Mobile deklariert die Berechtigung als `signature`.

```xml
<uses-permission android:name="app.sugarlicious.permission.GLUCOSE"/>
<!-- inside application -->
<receiver
    android:name="app.aaps.receivers.SugarliciousGlucoseReceiver"
    android:exported="true"
    android:permission="app.sugarlicious.permission.GLUCOSE"/>
```

Der explizite Intent hat die Action `app.sugarlicious.action.GLUCOSE_V1`. Das Zielpaket ist `info.nightscout.androidaps`.

| Extra | Android-Typ | Inhalt |
| --- | --- | --- |
| source | String | SUGARWEAR |
| glucoseMgDl | Double | Glukose in mg/dL |
| measuredAtEpochMs | Long | Messzeitpunkt in Unix-Millisekunden |
| receivedAtEpochMs | Long | Empfangszeitpunkt auf der Uhr in Unix-Millisekunden |
| sensorId | String | Sensoridentität |
| sessionId | String | Sitzung |
| sequenceNumber | Long, optional | Sensorsequenz |
| trend | String | DOUBLE_DOWN, SINGLE_DOWN, FORTY_FIVE_DOWN, FLAT, FORTY_FIVE_UP, SINGLE_UP, DOUBLE_UP oder UNKNOWN |
| deltaMgDl | Double, optional | Änderung in mg/dL |

AndroidAPS muss die aktive Quellenauswahl, Action, Pflichtfelder, Wertebereich, Zeitstempel, Sitzungswechsel und Duplikate vor der Übernahme prüfen. Der Empfang darf keinen erneuten Export desselben Messwerts auslösen.
