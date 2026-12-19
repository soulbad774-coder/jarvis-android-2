# J.A.R.V.I.S. Community backend setup

The Android Community tab and callable backend are included in this branch. The backend is not live until a Firebase project is configured and deployed.

## Required Firebase project setup

1. Create a Firebase project.
2. Add an Android app with application ID `app.jarvis.android`.
3. Download `google-services.json` and place it at `app/google-services.json`. Do not commit private service-account keys.
4. In Firebase Authentication, enable **Anonymous** sign-in. The app uses a persistent Firebase anonymous account until a real account-linking flow is added.
5. Create a Cloud Firestore database.
6. Install Firebase CLI and sign in from a trusted development machine.
7. From the repository root run:
   ```sh
   firebase use --add
   cd functions && npm install && cd ..
   firebase deploy --only functions,firestore:rules
   ```

## Developer identity and reserved ID

The reserved public username is `@badsoul110`. The server assigns routing ID `0000` only when the authenticated Firebase user has the trusted custom claim `developer: true`. Every other account receives a random, transactionally reserved ID from `0001`–`9999`. IDs are never returned by callable functions or displayed in the app.

Set the developer claim from a trusted Admin SDK environment after identifying the developer account's Firebase Auth UID:

```js
const { initializeApp } = require("firebase-admin/app");
const { getAuth } = require("firebase-admin/auth");
initializeApp();
getAuth().setCustomUserClaims("DEVELOPER_FIREBASE_AUTH_UID", { developer: true });
```

Never put Admin SDK credentials or the developer UID in the Android app or a public client bundle. The developer account must then register the exact username `badsoul110`.

## Security model

- Username uniqueness and routing-ID allocation happen in Firestore transactions.
- Client Firestore reads/writes are denied except recipient-only reads for incoming call/friend requests and abuse alerts.
- Call requests check receiver privacy, mutual-friend status, allowlist, and both sides' blocklists before creating an incoming request.
- Unknown, blocked, and privacy-denied destinations return the same `User unavailable` response.
- More than three permitted connection attempts in a rolling minute creates a 60-second sender mute and a recipient abuse alert.
- Numeric IDs are accepted only as transient callable inputs and remain server-side for routing. Do not add them to UI, analytics, logs, or local preferences.

## Current implementation boundary

The current client can register/search profiles, manage privacy, friends and blocklists, receive call requests, and announce the caller. It currently sends **call invitations/signaling only**. It does not yet carry live microphone audio: a production voice call still needs WebRTC peer connections, authenticated SDP/ICE exchange, TURN credentials, call accept/reject/timeout handling, and device/background audio lifecycle work. Do not present an accepted invitation as an active audio call until that transport is implemented and tested.

The developer claim and Firebase project setup are deployment prerequisites, not values to hardcode in source.
