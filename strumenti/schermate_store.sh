#!/bin/bash
# Le schermate per gli store, dalle prove (si lancia a mano: App iOS -> Run workflow).
#   App Store: iPhone 6,9" e iPad 13" nel simulatore, nelle 6 lingue;
#   Google Play: quelle dell'emulatore Android 17 (Pixel 7), portate a 1:2 (massimo di Play).
# Uso: schermate_store.sh <Palina.app del simulatore> <schermate dell'emulatore o ""> <uscita>
# Il risultato ha le cartelle di store/: android/<lingua>/images/phoneScreenshots/N.png e
# ios/<lingua>/<iphone69|ipad13>-N.png.
set +e
app="$1"
emulatore="$2"
uscita="$3"
mkdir -p "$uscita"
db="$app/Risorse/orario.db"
l64=$(sqlite3 "$db" "SELECT id FROM linee WHERE nome = '64' LIMIT 1")
termini=$(sqlite3 "$db" "SELECT id FROM fermate WHERE nome LIKE '%Termini%' LIMIT 1")

cartella_ios() { case $1 in it) echo it ;; en) echo en-US ;; fr) echo fr-FR ;; es) echo es-ES ;; de) echo de-DE ;; pt) echo pt-BR ;; esac; }
cartella_android() { case $1 in it) echo it-IT ;; en) echo en-US ;; fr) echo fr-FR ;; es) echo es-ES ;; de) echo de-DE ;; pt) echo pt-BR ;; esac; }
lavoro() { case $1 in it) echo Lavoro ;; en) echo Work ;; fr) echo Travail ;; es) echo Trabajo ;; de) echo Arbeit ;; pt) echo Trabalho ;; esac; }

# --- App Store
for tipo in iphone69 ipad13; do
  if [ "$tipo" = iphone69 ]; then
    d=$(xcrun simctl create store-iphone "iPhone 17 Pro Max" 2>/dev/null || xcrun simctl create store-iphone "iPhone 16 Pro Max" 2>/dev/null)
  else
    d=$(xcrun simctl create store-ipad "iPad Pro 13-inch (M5)" 2>/dev/null || xcrun simctl create store-ipad "iPad Pro 13-inch (M4)" 2>/dev/null)
  fi
  [ -z "$d" ] && { echo "nessun simulatore per $tipo"; continue; }
  xcrun simctl boot "$d"
  xcrun simctl bootstatus "$d" -b
  # la barra di stato pulita, come nelle schermate di Apple
  xcrun simctl status_bar "$d" override --time "9:41" --batteryState charged --batteryLevel 100 --cellularMode active --cellularBars 4 --wifiBars 3
  xcrun simctl install "$d" "$app"
  for lingua in it en fr es de pt; do
    c="$uscita/ios/$(cartella_ios $lingua)"
    mkdir -p "$c"
    foto() {
      n=$1; attesa=$2; shift 2
      xcrun simctl launch "$d" it.palinaroma -posizione 41.8958,12.4826 -lingua $lingua \
        -provaPreferiti "70078,$termini" -provaNomi "70078=$(lavoro $lingua)" "$@"
      sleep "$attesa"
      xcrun simctl io "$d" screenshot "$c/$tipo-$n.png"
      xcrun simctl terminate "$d" it.palinaroma
    }
    foto 1 14
    foto 2 12 -apri fermata:70078
    foto 3 18 -apri "linea:$l64" -direzione 0
    foto 4 20 -apri "tragitto:$termini" -apriPrimoTragitto YES
  done
  xcrun simctl shutdown "$d"
done

# --- Google Play (da 1080x2400 a 1200x2400: il lato lungo al massimo il doppio dell'altro)
if [ -n "$emulatore" ] && [ -d "$emulatore" ]; then
  metti() {
    sorgente=$(ls "$emulatore"/api37-$1*.png 2>/dev/null | head -1)
    [ -z "$sorgente" ] && return
    c="$uscita/android/$(cartella_android $2)/images/phoneScreenshots"
    mkdir -p "$c"
    alto=$(sips -g pixelHeight "$sorgente" | awk '/pixelHeight/ {print $2}')
    largo=$(sips -g pixelWidth "$sorgente" | awk '/pixelWidth/ {print $2}')
    minimo=$(( (alto + 1) / 2 ))
    if [ "$largo" -lt "$minimo" ]; then
      sips -p "$alto" "$minimo" --padColor 862633 "$sorgente" --out "$c/$3.png" > /dev/null
    else
      cp "$sorgente" "$c/$3.png"
    fi
  }
  metti 04-home-con-preferita it 1
  metti 03-fermata it 2
  metti 05-linea it 3
  metti 09-tragitto-dettaglio it 4
  metti 30-avvisami it 5
  for lingua in en fr es de pt; do
    metti "20-$lingua-home" $lingua 1
    metti "21-$lingua-fermata" $lingua 2
    metti "23-$lingua-linea" $lingua 3
  done
fi
find "$uscita" -name "*.png" | sort
