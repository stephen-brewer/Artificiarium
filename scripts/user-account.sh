#!/usr/bin/env bash

set -euo pipefail

readonly NAME=_artificiarium
readonly CLIENT_GROUP=artifici

log() { printf '%s\n' "user-account: $*"; }
die() { printf '%s\n' "user-account: ERROR: $*" >&2; exit 1; }

ACTION="${1:-}"
case "$ACTION" in
  create|destroy) : ;;
  *)              die "usage: $0 create|destroy" ;;
esac

[[ $(id -u) -eq 0 ]] || die "must run as root (use sudo)"

OS="$(uname -s)"
case "$OS" in
  Darwin|Linux) : ;;
  *)            die "unsupported platform: $OS" ;;
esac

if [[ "$OS" == Darwin ]]; then
  HOME_DIR="/Users/artificiarium"
else
  HOME_DIR="/home/artificiarium"
fi

free_id() {
  local kind="$1" id="$2" end="$3" db="/Users" key="UniqueID"
  [[ "$kind" == groups ]] && { db="/Groups"; key="PrimaryGroupID"; }
  while (( id <= end )); do
    if dscl . -list "$db" "$key" | awk -v id="$id" '$2 == id { found = 1 } END { exit !found }'; then
      id=$((id + 1))
    else
      echo "$id"
      return
    fi
  done
  die "no free $kind ID in range $2-$3"
}

if [[ "$OS" == Darwin ]]; then
  if [[ "$ACTION" == destroy ]]; then
    dscl . -delete "/Users/$NAME" 2>/dev/null || log "user $NAME not present"
    dscl . -delete "/Groups/$NAME" 2>/dev/null || log "group $NAME not present"
    rm -rf "$HOME_DIR"
    log "account $NAME removed"
    log "group $CLIENT_GROUP left in place (to remove it: dseditgroup -o delete $CLIENT_GROUP)"
    exit 0
  fi
  if ! dscl . -read "/Groups/$NAME" >/dev/null 2>&1; then
    dscl . -create "/Groups/$NAME"
    dscl . -create "/Groups/$NAME" PrimaryGroupID "$(free_id groups 400 499)"
  fi
  if ! dscl . -read "/Users/$NAME" >/dev/null 2>&1; then
    dscl . -create "/Users/$NAME"
    dscl . -create "/Users/$NAME" UniqueID "$(free_id users 400 499)"
    dscl . -create "/Users/$NAME" NFSHomeDirectory "$HOME_DIR"
  fi
  dscl . -create "/Users/$NAME" PrimaryGroupID "$(dscl . -read "/Groups/$NAME" PrimaryGroupID | awk '{print $2}')"
  dscl . -create "/Users/$NAME" UserShell /usr/bin/false
  dscl . -create "/Users/$NAME" Password "*"
  dscl . -create "/Users/$NAME" IsHidden 1
else
  if [[ "$ACTION" == destroy ]]; then
    userdel --remove "$NAME" 2>/dev/null || log "user $NAME not present"
    groupdel "$NAME" 2>/dev/null || log "group $NAME not present"
    log "account $NAME removed"
    exit 0
  fi
  if ! id "$NAME" >/dev/null 2>&1; then
    useradd --system --create-home --home-dir "$HOME_DIR" --user-group --shell /bin/false "$NAME"
  fi
  passwd -l "$NAME" >/dev/null
fi

mkdir -p "$HOME_DIR"
chown "$NAME:$NAME" "$HOME_DIR"
chmod 0700 "$HOME_DIR"

if [[ "$OS" == Darwin ]]; then
  if ! dscl . -read "/Groups/$CLIENT_GROUP" >/dev/null 2>&1; then
    dseditgroup -o create "$CLIENT_GROUP"
    log "group $CLIENT_GROUP created"
  fi
  members="$(dscl . -read "/Groups/$CLIENT_GROUP" GroupMembership 2>/dev/null || true)"
  if [[ -n "${SUDO_USER:-}" && "$SUDO_USER" != root && "$SUDO_USER" != "$NAME" ]]; then
    case " $members " in
      *" $SUDO_USER "*) : ;;
      *)
        dseditgroup -o edit -a "$SUDO_USER" -t user "$CLIENT_GROUP"
        log "added $SUDO_USER to $CLIENT_GROUP"
        ;;
    esac
  fi
  case " $members " in
    *" $NAME "*) die "$NAME must not be a member of $CLIENT_GROUP (remove it with: dseditgroup -o edit -d $NAME -t user $CLIENT_GROUP)" ;;
  esac
fi

log "account $NAME ready (home: $HOME_DIR)"
