"""Interactive HTTPS smoke test; prints statuses only, no credentials."""
import getpass
import json
import urllib.error
import urllib.request

BASE = "https://103-155-224-184.sslip.io/api"


def call(path, method="GET", data=None, token=None, device_token=None):
    headers = {}
    if token:
        headers["Authorization"] = "Bearer " + token
    if device_token:
        headers["X-Device-Token"] = device_token
    if data is not None:
        headers["Content-Type"] = "application/json"
    request = urllib.request.Request(BASE + path, method=method, headers=headers,
                                     data=json.dumps(data).encode() if data is not None else None)
    try:
        with urllib.request.urlopen(request, timeout=10) as response:
            return response.status, json.load(response)
    except urllib.error.HTTPError as error:
        return error.code, json.load(error)


def main():
    current = getpass.getpass("Kata sandi awal: ")
    updated = getpass.getpass("Kata sandi akhir baru: ")
    status, login = call("/login", "POST", {"username": "smart_market", "password": current})
    assert status == 200 and login["role"] == "super_admin" and login["must_change_password"]
    print("login=200 role=super_admin force_change=true")
    token = login["token"]
    status, _ = call("/super/overview", token=token)
    assert status == 403
    print("overview_before_change=403")
    status, _ = call("/account/change-password", "POST", {"current_password": current, "new_password": updated}, token)
    assert status == 200
    print("password_change=200")
    status, login = call("/login", "POST", {"username": "smart_market", "password": updated})
    assert status == 200 and not login["must_change_password"]
    token = login["token"]
    status, accounts = call("/admin/accounts?page=1&limit=25", token=token)
    assert status == 200 and accounts["total"] >= 1
    print(f"accounts=200 total={accounts['total']}")
    status, overview = call("/super/overview", token=token)
    assert status == 200
    print(f"overview=200 components={len(overview['components'])}")
    status, _ = call("/super/settings", "POST", {"key": "rfid_enabled", "value": overview["settings"]["rfid_enabled"]}, token)
    assert status == 200
    print("setting_update=200")
    status, issued = call("/super/device-tokens", "POST", {"component": "RFID", "device_id": "smoke-test"}, token)
    assert status == 201
    status, heartbeat = call("/device/heartbeat", "POST", {"status": "online", "detail": "smoke test"}, device_token=issued["token"])
    assert status == 200 and heartbeat["component"] == "RFID"
    status, _ = call(f"/super/device-tokens/{issued['id']}/revoke", "POST", {}, token)
    assert status == 200
    status, _ = call("/device/heartbeat", "POST", {"status": "online"}, device_token=issued["token"])
    assert status == 401
    print("device_issue=201 heartbeat=200 revoke=200 revoked_heartbeat=401")


if __name__ == "__main__":
    main()
