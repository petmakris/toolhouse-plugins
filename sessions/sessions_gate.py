"""The page opens with no password for the owner's own devices: the proxy's signed identity header proves who calls.

devdomains' Caddy asks the tailnet who is calling, puts the answer on every proxied request (`X-Tailnet-Identity`,
`-Login`, `-Device`, `-Address`) and signs it (`X-Tailnet-Proof`: `v1=` and the HMAC-SHA256 of those four values joined
by newlines after `v1`, keyed with a file only the proxy's owner can read). A header counts only when its proof
matches, so a caller that reaches the page's port around the proxy cannot claim a login.

Settings, from the environment or from ~/.config/sessions-ui/identity.env (KEY=VALUE lines; SESSIONS_IDENTITY_ENV moves
it), read on every request so a change needs no restart:

- `SESSIONS_OWNER_LOGINS`: the logins that open the page, separated by spaces or commas. Empty: nobody by identity.
- `SESSIONS_IDENTITY_KEY_FILE`: the proxy's signing key file. Unreadable or empty: nobody by identity.
- `SESSIONS_ADMIT_LOCAL`: 1 where only the machine's own user reaches the proxy from the machine itself (a Mac with the
  Tailscale app). The proxy signs such a caller `local`. Leave it unset where a userspace tailnet hands other people's
  requests to the proxy from 127.0.0.1.

Without a matching identity the page's token (cookie or Bearer) still opens it, as before.
"""

from __future__ import annotations

import hashlib
import hmac
import os
from pathlib import Path
from typing import Mapping

IDENTITY = "X-Tailnet-Identity"
LOGIN = "X-Tailnet-Login"
DEVICE = "X-Tailnet-Device"
ADDRESS = "X-Tailnet-Address"
PROOF = "X-Tailnet-Proof"
KEYS = ("SESSIONS_OWNER_LOGINS", "SESSIONS_IDENTITY_KEY_FILE", "SESSIONS_ADMIT_LOCAL")


def settings(env: Mapping[str, str] | None = None) -> dict:
    env = os.environ if env is None else env
    out = {}
    path = Path(env.get("SESSIONS_IDENTITY_ENV") or "~/.config/sessions-ui/identity.env").expanduser()
    try:
        for line in path.read_text(encoding="utf-8").splitlines():
            k, sep, v = line.strip().partition("=")
            if sep and k in KEYS:
                out[k] = v.strip()
    except (OSError, UnicodeDecodeError):
        pass
    for k in KEYS:
        if env.get(k):
            out[k] = env[k]
    return out


def owners(conf: Mapping[str, str]) -> frozenset:
    raw = conf.get("SESSIONS_OWNER_LOGINS", "")
    return frozenset(p.lower() for p in raw.replace(",", " ").split() if p)


def read_key(conf: Mapping[str, str]) -> bytes | None:
    path = conf.get("SESSIONS_IDENTITY_KEY_FILE", "").strip()
    if not path:
        return None
    try:
        key = Path(path).expanduser().read_bytes().strip()
    except OSError:
        return None
    return key or None


def sign(key: bytes, identity: str, login: str, device: str, address: str) -> str:
    msg = "\n".join(("v1", identity, login, device, address)).encode("utf-8", "surrogateescape")
    return "v1=" + hmac.new(key, msg, hashlib.sha256).hexdigest()


def _proven(headers, key: bytes | None) -> tuple[str, str] | None:
    """(identity, login) when the proof matches, else None."""
    if not key:
        return None
    identity, login, device, address, proof = [str(headers.get(h) or "").strip()
                                               for h in (IDENTITY, LOGIN, DEVICE, ADDRESS, PROOF)]
    if not proof:
        return None
    if not hmac.compare_digest(proof.encode("utf-8", "surrogateescape"),
                               sign(key, identity, login, device, address).encode()):
        return None
    return identity, login.lower()


def admits(headers, env: Mapping[str, str] | None = None) -> bool:
    """Whether the proxy vouches for an owner login, or, where the setting allows it, for the machine itself."""
    conf = settings(env)
    got = _proven(headers, read_key(conf))
    if not got:
        return False
    identity, login = got
    if identity == "ok" and login and login in owners(conf):
        return True
    local = conf.get("SESSIONS_ADMIT_LOCAL", "").strip().lower() in ("1", "true", "yes")
    return identity == "local" and local
