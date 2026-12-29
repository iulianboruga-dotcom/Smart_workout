# Smart Workout

Aplicație Android personală pentru alergare și calistenie, cu telefonul în buzunar.

## Ce face

- **Alergare:** traseu pe hartă, km/h acum, mediu și maxim, distanță, timp în mișcare, urcare, viteza pe fiecare kilometru.
- **Tracțiuni și flotări:** numărate din accelerometru și giroscop, cu un bip la fiecare repetare. La final confirmi sau corectezi numărul.
- **Picioare la bară:** numărate din unghiul coapsei.
- **Mers în mâini:** secundele petrecute cu corpul inversat.
- **Alt exercițiu:** adăugat manual.
- **Export:** GPX pentru Komoot și alte aplicații; „Date brute” pentru reglarea numărătorii.

Fără cont și fără server. Internetul se folosește numai pentru harta OpenStreetMap; zonele deja văzute rămân o vreme pe telefon.

## Cum se face o serie

1. Apeși exercițiul și bagi telefonul în buzunarul din față (10 secunde, reglabil în Setări).
2. După bipul lung începi. La mersul în mâini, stai drept o secundă înainte.
3. Scoți telefonul, ții apăsat pe butonul mare și confirmi numărul.

Mișcarea de la scoaterea telefonului nu se numără.

## Senzorii pe tot antrenamentul

`senzori-continuu.csv` conține accelerometrul și giroscopul la ~50 Hz, de la început până la sfârșit, inclusiv în pauză. `t_ms` e în aceeași oră (UTC) ca `track.csv` și `sets.csv`. Datele servesc la recunoașterea seriilor fără butoane, care nu există încă. Se oprește din Setări.

## Compilare

La fiecare `push`, GitHub Actions rulează testele și publică `SmartWorkout.apk` în Releases.

## Structură

```
android/app/src/main/java/ro/iulian/smartworkout/
  domain/    calcule fără Android: traseu, repetări, mers în mâini
  data/      stocarea pe fișiere, GPX, setări
  tracking/  serviciul care înregistrează
  ui/        ecranele
```

Pragurile numărătorii sunt în `domain/Exercises.kt` (`PULL_UPS`, `PUSH_UPS`). Au fost alese pe mișcări simulate și trebuie reglate pe înregistrări reale: în „Date brute”, `sets.csv` are și numărul găsit de telefon, și cel confirmat, iar `senzori-*.csv` conține citirile fiecărei serii.
