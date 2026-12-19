const { onCall, HttpsError } = require("firebase-functions/v2/https");
const { initializeApp } = require("firebase-admin/app");
const { getFirestore, FieldValue, Timestamp } = require("firebase-admin/firestore");
const { randomInt } = require("node:crypto");

initializeApp();
const db = getFirestore();
const RESERVED_USERNAME = "badsoul110";
const ID_MIN = 1;
const ID_MAX = 9999;
const RATE_WINDOW_MS = 60_000;
const MAX_ATTEMPTS = 3;
const TEMP_MUTE_MS = 60_000;

function requireAuth(request) {
  if (!request.auth) throw new HttpsError("unauthenticated", "Sign in required.");
  return request.auth;
}
function cleanUsername(value) {
  return String(value || "").trim().replace(/^@/, "").toLowerCase();
}
function validUsername(value) {
  return /^[a-z0-9_]{3,20}$/.test(value);
}
function unavailable() {
  // Deliberately identical for unknown, blocked and privacy-denied recipients.
  return { status: "unavailable", message: "User unavailable" };
}
function privateId(uid) {
  return db.collection("users").doc(uid);
}

// Confirms that the callable backend is deployed and Firestore is actually provisioned.
exports.communityHealth = onCall(async (request) => {
  requireAuth(request);
  await db.collection("_communityHealth").limit(1).get();
  return { status: "ready" };
});

exports.registerCommunityProfile = onCall(async (request) => {
  const auth = requireAuth(request);
  const username = cleanUsername(request.data && request.data.username);
  if (!validUsername(username)) throw new HttpsError("invalid-argument", "Username must be 3–20 letters, numbers or underscores.");
  const isDeveloper = auth.token && auth.token.developer === true;
  if (username === RESERVED_USERNAME && !isDeveloper) {
    throw new HttpsError("already-exists", "That username is reserved.");
  }
  if (isDeveloper && username !== RESERVED_USERNAME) {
    throw new HttpsError("failed-precondition", "The developer account must use @badsoul110.");
  }

  const uid = auth.uid;
  const userRef = privateId(uid);
  const usernameRef = db.collection("usernames").doc(username);
  const result = await db.runTransaction(async (tx) => {
    const [userSnap, nameSnap] = await Promise.all([tx.get(userRef), tx.get(usernameRef)]);
    if (nameSnap.exists && nameSnap.data().uid !== uid) {
      throw new HttpsError("already-exists", "Username is already taken.");
    }
    if (userSnap.exists) {
      const current = userSnap.data();
      if (current.username !== username) {
        throw new HttpsError("failed-precondition", "Changing a username requires the account rename flow.");
      }
      return { username, registered: true };
    }

    let assignedId = "0000";
    if (!isDeveloper) {
      let found = false;
      for (let i = 0; i < 40; i += 1) {
        const candidate = String(randomInt(ID_MIN, ID_MAX + 1)).padStart(4, "0");
        const idRef = db.collection("usersById").doc(candidate);
        const idSnap = await tx.get(idRef);
        if (!idSnap.exists) {
          assignedId = candidate;
          found = true;
          break;
        }
      }
      if (!found) throw new HttpsError("resource-exhausted", "No community IDs are currently available.");
    } else {
      const reserved = await tx.get(db.collection("usersById").doc("0000"));
      if (reserved.exists && reserved.data().uid !== uid) {
        throw new HttpsError("already-exists", "Developer routing ID is already assigned.");
      }
    }

    tx.create(usernameRef, { uid, createdAt: FieldValue.serverTimestamp() });
    tx.create(db.collection("usersById").doc(assignedId), { uid, createdAt: FieldValue.serverTimestamp() });
    tx.create(userRef, {
      username,
      privateRoutingId: assignedId,
      privacyMode: "Everyone",
      createdAt: FieldValue.serverTimestamp()
    });
    return { username, registered: true };
  });
  // Never return the private numeric ID to the client.
  return result;
});

exports.setCommunityPrivacy = onCall(async (request) => {
  const auth = requireAuth(request);
  const mode = String(request.data && request.data.mode || "");
  if (!["Everyone", "Friends", "Allowlist", "Nobody"].includes(mode)) {
    throw new HttpsError("invalid-argument", "Invalid privacy mode.");
  }
  const profileRef = privateId(auth.uid);
  const profile = await profileRef.get();
  if (!profile.exists) throw new HttpsError("failed-precondition", "Register a Community username first.");
  await profileRef.update({ privacyMode: mode, updatedAt: FieldValue.serverTimestamp() });
  return { status: "ok" };
});

exports.setCommunityContactPermission = onCall(async (request) => {
  const auth = requireAuth(request);
  const targetUsername = cleanUsername(request.data && request.data.username);
  if (!validUsername(targetUsername)) throw new HttpsError("invalid-argument", "Invalid username.");
  const [ownerProfile, targetSnap] = await Promise.all([
    privateId(auth.uid).get(),
    db.collection("usernames").doc(targetUsername).get()
  ]);
  if (!ownerProfile.exists || !targetSnap.exists || targetSnap.data().uid === auth.uid) return unavailable();
  const targetUid = targetSnap.data().uid;
  const ref = privateId(auth.uid).collection("allowedCallers").doc(targetUid);
  await ref.set({ createdAt: FieldValue.serverTimestamp() });
  return { status: "ok" };
});

exports.blockCommunityUser = onCall(async (request) => {
  const auth = requireAuth(request);
  const raw = String(request.data && request.data.user || "").trim();
  let targetUid = null;
  if (/^\d{4}$/.test(raw)) {
    const snap = await db.collection("usersById").doc(raw).get();
    if (snap.exists) targetUid = snap.data().uid;
  } else {
    const username = cleanUsername(raw);
    if (validUsername(username)) {
      const snap = await db.collection("usernames").doc(username).get();
      if (snap.exists) targetUid = snap.data().uid;
    }
  }
  if (!targetUid || targetUid === auth.uid) return unavailable();
  await privateId(auth.uid).collection("blockedCallers").doc(targetUid).set({
    createdAt: FieldValue.serverTimestamp()
  });
  return { status: "ok" };
});

exports.requestCommunityCall = onCall(async (request) => {
  const auth = requireAuth(request);
  const raw = String(request.data && request.data.user || "").trim();
  const callerRef = privateId(auth.uid);
  const callerSnap = await callerRef.get();
  if (!callerSnap.exists) return unavailable();
  const caller = callerSnap.data();
  let targetUid = null;
  if (/^\d{4}$/.test(raw)) {
    const target = await db.collection("usersById").doc(raw).get();
    if (target.exists) targetUid = target.data().uid;
  } else {
    const username = cleanUsername(raw);
    if (validUsername(username)) {
      const target = await db.collection("usernames").doc(username).get();
      if (target.exists) targetUid = target.data().uid;
    }
  }
  if (!targetUid || targetUid === auth.uid) return unavailable();

  const receiverRef = privateId(targetUid);
  const rateRef = db.collection("rateLimits").doc(auth.uid);
  const requestRef = db.collection("callRequests").doc();
  const now = Date.now();
  const outcome = await db.runTransaction(async (tx) => {
    const [receiverSnap, blockSnap, callerBlockSnap, rateSnap] = await Promise.all([
      tx.get(receiverRef),
      tx.get(receiverRef.collection("blockedCallers").doc(auth.uid)),
      tx.get(callerRef.collection("blockedCallers").doc(targetUid)),
      tx.get(rateRef)
    ]);
    if (!receiverSnap.exists || blockSnap.exists || callerBlockSnap.exists) return { allowed: false };
    const receiver = receiverSnap.data();
    const mode = receiver.privacyMode || "Everyone";
    let permitted = mode === "Everyone";
    if (mode === "Friends") {
      const [a, b] = await Promise.all([
        tx.get(callerRef.collection("friends").doc(targetUid)),
        tx.get(receiverRef.collection("friends").doc(auth.uid))
      ]);
      permitted = a.exists && b.exists;
    } else if (mode === "Allowlist") {
      const allow = await tx.get(receiverRef.collection("allowedCallers").doc(auth.uid));
      permitted = allow.exists;
    }
    if (mode === "Nobody" || !permitted) return { allowed: false };

    const rate = rateSnap.exists ? rateSnap.data() : {};
    const windowStart = Number(rate.windowStart || 0);
    const activeWindow = now - windowStart < RATE_WINDOW_MS;
    const nextWindowStart = activeWindow ? windowStart : now;
    const attempts = activeWindow ? Number(rate.attempts || 0) + 1 : 1;
    const mutedUntil = Number(rate.mutedUntil || 0);
    if (mutedUntil > now) return { allowed: false };
    if (attempts > MAX_ATTEMPTS) {
      tx.set(rateRef, {
        windowStart: now,
        attempts,
        mutedUntil: now + TEMP_MUTE_MS,
        updatedAt: FieldValue.serverTimestamp()
      });
      const alertRef = receiverRef.collection("abuseAlerts").doc();
      tx.create(alertRef, {
        callerUsername: caller.username,
        reason: "rate_limit",
        createdAt: FieldValue.serverTimestamp()
      });
      return { allowed: false, rateLimited: true };
    }
    tx.set(rateRef, { windowStart: nextWindowStart, attempts, updatedAt: FieldValue.serverTimestamp() }, { merge: true });
    tx.create(requestRef, {
      callerUid: auth.uid,
      receiverUid: targetUid,
      callerUsername: caller.username,
      status: "ringing",
      createdAt: FieldValue.serverTimestamp(),
      expiresAt: Timestamp.fromMillis(now + 30_000)
    });
    return { allowed: true };
  });

  if (!outcome.allowed) return unavailable();
  // The receiver app listens to its own pending callRequests and announces the caller.
  // No microphone audio or media stream is routed by this request.
  return { status: "ringing", requestId: requestRef.id };
});

exports.lookupCommunityUser = onCall(async (request) => {
  const auth = requireAuth(request);
  const raw = String(request.data && request.data.user || "").trim();
  let targetUid = null;
  if (/^\d{4}$/.test(raw)) {
    const snap = await db.collection("usersById").doc(raw).get();
    if (snap.exists) targetUid = snap.data().uid;
  } else {
    const username = cleanUsername(raw);
    if (validUsername(username)) {
      const snap = await db.collection("usernames").doc(username).get();
      if (snap.exists) targetUid = snap.data().uid;
    }
  }
  if (!targetUid || targetUid === auth.uid) return unavailable();
  const [blockedByTarget, blockedByCaller, targetProfile] = await Promise.all([
    privateId(targetUid).collection("blockedCallers").doc(auth.uid).get(),
    privateId(auth.uid).collection("blockedCallers").doc(targetUid).get(),
    privateId(targetUid).get()
  ]);
  if (blockedByTarget.exists || blockedByCaller.exists || !targetProfile.exists) return unavailable();
  return { status: "found", username: targetProfile.data().username };
});

exports.respondCommunityCall = onCall(async (request) => {
  const auth = requireAuth(request);
  const requestId = String(request.data && request.data.requestId || "");
  const decision = String(request.data && request.data.decision || "");
  if (!/^[A-Za-z0-9]{10,40}$/.test(requestId) || !["accept", "decline"].includes(decision)) {
    throw new HttpsError("invalid-argument", "Invalid call response.");
  }
  const ref = db.collection("callRequests").doc(requestId);
  const result = await db.runTransaction(async (tx) => {
    const snap = await tx.get(ref);
    if (!snap.exists || snap.data().receiverUid !== auth.uid || snap.data().status !== "ringing") return false;
    const expiry = snap.data().expiresAt;
    if (expiry && expiry.toMillis() <= Date.now()) return false;
    tx.update(ref, {
      status: decision === "accept" ? "accepted" : "declined",
      respondedAt: FieldValue.serverTimestamp()
    });
    return true;
  });
  return result ? { status: decision === "accept" ? "accepted" : "declined" } : unavailable();
});

exports.unblockCommunityUser = onCall(async (request) => {
  const auth = requireAuth(request);
  const raw = String(request.data && request.data.user || "").trim();
  let targetUid = null;
  if (/^\d{4}$/.test(raw)) {
    const snap = await db.collection("usersById").doc(raw).get();
    if (snap.exists) targetUid = snap.data().uid;
  } else {
    const username = cleanUsername(raw);
    if (validUsername(username)) {
      const snap = await db.collection("usernames").doc(username).get();
      if (snap.exists) targetUid = snap.data().uid;
    }
  }
  if (!targetUid || targetUid === auth.uid) return unavailable();
  await privateId(auth.uid).collection("blockedCallers").doc(targetUid).delete();
  return { status: "ok" };
});

exports.requestCommunityFriend = onCall(async (request) => {
  const auth = requireAuth(request);
  const username = cleanUsername(request.data && request.data.username);
  if (!validUsername(username)) throw new HttpsError("invalid-argument", "Invalid username.");
  const [callerSnap, targetName] = await Promise.all([
    privateId(auth.uid).get(),
    db.collection("usernames").doc(username).get()
  ]);
  if (!callerSnap.exists || !targetName.exists || targetName.data().uid === auth.uid) return unavailable();
  const targetUid = targetName.data().uid;
  const [blockedByTarget, blockedByCaller] = await Promise.all([
    privateId(targetUid).collection("blockedCallers").doc(auth.uid).get(),
    privateId(auth.uid).collection("blockedCallers").doc(targetUid).get()
  ]);
  if (blockedByTarget.exists || blockedByCaller.exists) return unavailable();
  await privateId(targetUid).collection("friendRequests").doc(auth.uid).set({
    callerUsername: callerSnap.data().username,
    createdAt: FieldValue.serverTimestamp()
  });
  return { status: "request_sent" };
});

exports.respondCommunityFriendRequest = onCall(async (request) => {
  const auth = requireAuth(request);
  const callerUid = String(request.data && request.data.callerUid || "");
  const accept = request.data && request.data.accept === true;
  if (!/^[A-Za-z0-9_-]{20,128}$/.test(callerUid) || callerUid === auth.uid) {
    throw new HttpsError("invalid-argument", "Invalid friend request.");
  }
  const requestRef = privateId(auth.uid).collection("friendRequests").doc(callerUid);
  const callerFriendRef = privateId(callerUid).collection("friends").doc(auth.uid);
  const receiverFriendRef = privateId(auth.uid).collection("friends").doc(callerUid);
  const ok = await db.runTransaction(async (tx) => {
    const snap = await tx.get(requestRef);
    if (!snap.exists) return false;
    if (accept) {
      const [a, b] = await Promise.all([
        tx.get(privateId(auth.uid).collection("blockedCallers").doc(callerUid)),
        tx.get(privateId(callerUid).collection("blockedCallers").doc(auth.uid))
      ]);
      if (a.exists || b.exists) return false;
      tx.set(callerFriendRef, { createdAt: FieldValue.serverTimestamp() });
      tx.set(receiverFriendRef, { createdAt: FieldValue.serverTimestamp() });
    }
    tx.delete(requestRef);
    return true;
  });
  return ok ? { status: accept ? "friends" : "declined" } : unavailable();
});
