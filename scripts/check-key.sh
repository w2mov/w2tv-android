#!/usr/bin/env bash
# Confere a chave da Play Store antes de compilar. Nunca mostra senha nem apelido no log.
# Uso: check-key.sh <arquivo.p12> <arquivo-env-de-saida>
set -u
KS="$1"; OUT="$2"
trim() { printf '%s' "$1" | tr -d '\r\n' | sed 's/^[[:space:]]*//;s/[[:space:]]*$//'; }
fail() { echo "::error::$1"; exit 1; }
# a senha vai por variável de ambiente, não pela linha de comando
opens() { KP="$1" keytool -list -storetype PKCS12 -keystore "$KS" -storepass:env KP >/dev/null 2>&1; }

[ -s "$KS" ] || fail "RELEASE_KEYSTORE_B64 não é um arquivo válido: cole de novo o texto do PowerShell."
openssl asn1parse -inform DER -in "$KS" >/dev/null 2>&1 || fail "RELEASE_KEYSTORE_B64 não é um .p12 inteiro: cole de novo o texto do PowerShell."

STORE=$(trim "${RELEASE_STORE_PASSWORD:-}"); KEY=$(trim "${RELEASE_KEY_PASSWORD:-}")
[ -n "$STORE" ] || fail "RELEASE_STORE_PASSWORD está vazio."
if opens "$STORE"; then PASS="$STORE"
elif [ -n "$KEY" ] && opens "$KEY"; then PASS="$KEY"; echo "::warning::A senha certa é a de RELEASE_KEY_PASSWORD; a de RELEASE_STORE_PASSWORD está errada."
else fail "Nem RELEASE_STORE_PASSWORD nem RELEASE_KEY_PASSWORD abrem este .p12: a senha não é a deste arquivo."
fi
[ "$PASS" = "${RELEASE_STORE_PASSWORD:-}" ] || echo "::add-mask::$PASS"

INFO=$(KP="$PASS" LC_ALL=C keytool -J-Duser.language=en -list -v -storetype PKCS12 -keystore "$KS" -storepass:env KP 2>/dev/null)
# a chave da beta é pública (está no repositório): não pode assinar a versão da loja
if grep -q "30:13:25:50:B5:3E:37:40:C2:1F:66:B0:62:45:2C:DA:8A:AD:C1:EB:A8:9F:B4:6A:A2:E0:94:13:1C:83:37:7E" <<<"$INFO"; then
  fail "Esta é a chave pública da beta (w2tv-debug.p12). A Play Store precisa de uma chave nova e privada."
fi
ALIASES=$(sed -n 's/^Alias name: //p' <<<"$INFO")
ALIAS=$(trim "${RELEASE_KEY_ALIAS:-}")
if ! grep -qixF -- "$ALIAS" <<<"$ALIASES"; then
  [ "$(grep -c . <<<"$ALIASES")" = 1 ] || fail "RELEASE_KEY_ALIAS não existe nesta chave."
  ALIAS="$ALIASES"; echo "Apelido corrigido automaticamente."
fi
# no .p12 a senha da chave é a mesma do arquivo
D="FIM_$(openssl rand -hex 16)"
for v in "RELEASE_KEYSTORE_FILE=$KS" "RELEASE_STORE_PASSWORD=$PASS" "RELEASE_KEY_PASSWORD=$PASS" "RELEASE_KEY_ALIAS=$ALIAS"; do
  printf '%s<<%s\n%s\n%s\n' "${v%%=*}" "$D" "${v#*=}" "$D" >> "$OUT"
done
echo "Chave conferida: senha e apelido certos."
