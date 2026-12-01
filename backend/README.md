# Sunlight relay

Self-hosted JSON relay matching Android `CloudSyncClient`; Python 3.10+ standard library only.

## Run locally

```sh
cd backend
export SUNLIGHT_BEARER_TOKEN="$(openssl rand -hex 32)"
export SUNLIGHT_DB_PATH="$PWD/data/sunlight.sqlite3"
python3 server.py
```

Defaults: `127.0.0.1:8080`, SQLite at `./data/sunlight.sqlite3`. Required environment variable: `SUNLIGHT_BEARER_TOKEN` (minimum 32 characters). Optional: `SUNLIGHT_HOST`, `SUNLIGHT_PORT`, `SUNLIGHT_DB_PATH`.

The service listens on loopback by default. A local HTTP client can smoke-test the API, but the Android app rejects HTTP, so local plain-HTTP testing does not verify app sync. For internet use, run it on a controlled host behind a TLS reverse proxy such as Caddy or nginx, with a certificate trusted by Android by default. The reverse proxy must forward `/v1/sunlight/state` to the service; configure certificate renewal and firewall rules there. Never expose plain HTTP publicly. Keep the token out of source control, command logs, URLs and screenshots; protect and back up the SQLite database.

## Protocol and isolation

- `PUT /v1/sunlight/state` accepts and stores the state JSON used by the Android app; responds with the selected latest state.
- `GET /v1/sunlight/state` returns that state; before the first PUT it returns `404`.
- Both calls require `Authorization: Bearer <token>`.
- This is a single-user, single-token instance: all authorized devices share one state. The configured token is required for every state operation; different tokens are rejected. For separate users, deploy separate instances and databases. There is no user registration or token revocation management.
- On PUT, `updatedAt` is compared atomically; an older update cannot overwrite a newer one. Equal timestamps accept the most recent PUT.
- State is limited to the fields encoded by `CloudSyncClient`; invalid dates, negative values, non-finite numbers and oversized bodies are rejected.

The mobile and Wear apps each provide a “无 GMS 云同步” configuration section. Enter the same HTTPS base URL (without `/v1/sunlight/state`) and bearer token on each device; save separately. Their app-private preferences and Android Keystore keys are device-local, so the watch does not read phone storage and the app does not send the token over the Wear Data Layer. The token is AES-GCM encrypted per device and never embedded in the APK or repository. The UI also offers manual sync and parses the merged state returned by PUT, without an extra GET; no server deployment or real-device sync is implied.

## Test

```sh
python3 -m unittest -v test_server.py
```
