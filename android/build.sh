#!/usr/bin/env bash
# Gera o APK sem Gradle, com as ferramentas do Ubuntu:
#   sudo apt-get install android-sdk-platform-23 aapt apksigner dalvik-exchange zipalign
# Uso: KS=caminho/chave.jks KS_SENHA=... ./build.sh  -> saida/Painel-de-Demandas.apk
set -euo pipefail
cd "$(dirname "$0")"
JAR=${ANDROID_JAR:-/usr/lib/android-sdk/platforms/android-23/android.jar}
: "${KS:?defina KS (arquivo da chave)}" "${KS_SENHA:?defina KS_SENHA}"
rm -rf build saida && mkdir -p build/gen build/obj saida
aapt package -f -m -J build/gen -M AndroidManifest.xml -S res -I "$JAR"
javac -nowarn --release 8 -Xlint:-options -classpath "$JAR" -d build/obj \
  $(find src build/gen -name '*.java')
dalvik-exchange --dex --output=build/classes.dex build/obj
aapt package -f -0 arsc -M AndroidManifest.xml -S res -I "$JAR" -F build/sem-assinatura.apk
(cd build && aapt add -f sem-assinatura.apk classes.dex >/dev/null)
zipalign -f -p 4 build/sem-assinatura.apk build/alinhado.apk
apksigner sign --ks "$KS" --ks-pass env:KS_SENHA --out saida/Painel-de-Demandas.apk build/alinhado.apk
apksigner verify --print-certs saida/Painel-de-Demandas.apk | head -3
echo "OK: $(pwd)/saida/Painel-de-Demandas.apk"
