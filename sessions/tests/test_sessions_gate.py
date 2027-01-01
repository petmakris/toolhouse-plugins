"""The page opens for an owner login the proxy signed, and for nobody else without the token."""
import os
import sys

sys.path.insert(0, os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
import sessions_gate as g  # noqa: E402


def env_for(tmp_path, **extra):
    key = tmp_path / "identity.key"
    key.write_text("k3y\n")
    conf = tmp_path / "identity.env"
    conf.write_text("SESSIONS_OWNER_LOGINS=me@example.com\nSESSIONS_IDENTITY_KEY_FILE=%s\n" % key)
    return {"SESSIONS_IDENTITY_ENV": str(conf), **extra}


def headers(identity, login, key=b"k3y", device="phone", address="100.1.2.3", proof=None):
    return {g.IDENTITY: identity, g.LOGIN: login, g.DEVICE: device, g.ADDRESS: address,
            g.PROOF: proof if proof is not None else g.sign(key, identity, login, device, address)}


def test_owner_login_with_matching_proof_opens(tmp_path):
    assert g.admits(headers("ok", "Me@Example.com"), env_for(tmp_path))


def test_other_login_is_refused(tmp_path):
    assert not g.admits(headers("ok", "someone@example.com"), env_for(tmp_path))


def test_forged_proof_is_refused(tmp_path):
    assert not g.admits(headers("ok", "me@example.com", key=b"wrong"), env_for(tmp_path))
    assert not g.admits(headers("ok", "me@example.com", proof=""), env_for(tmp_path))


def test_local_only_where_the_setting_allows_it(tmp_path):
    h = headers("local", "", address="127.0.0.1")
    assert not g.admits(h, env_for(tmp_path))
    assert g.admits(h, env_for(tmp_path, SESSIONS_ADMIT_LOCAL="1"))


def test_no_settings_admits_nobody(tmp_path):
    assert not g.admits(headers("ok", "me@example.com"), {"SESSIONS_IDENTITY_ENV": str(tmp_path / "none")})
