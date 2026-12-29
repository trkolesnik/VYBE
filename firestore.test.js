import test, { before, after, beforeEach } from 'node:test';
import fs from 'node:fs';
import {
  initializeTestEnvironment,
  assertSucceeds,
  assertFails,
} from '@firebase/rules-unit-testing';

const PROJECT_ID = 'vybe-rules-test';
const DATABASE_ID = 'ai-studio-android-vybe-59f58b64-fa6d-4530-ba6e-5157ec6f0205';

let testEnv;

before(async () => {
  testEnv = await initializeTestEnvironment({
    projectId: PROJECT_ID,
    firestore: {
      databaseId: DATABASE_ID,
      rules: fs.readFileSync('firestore.rules', 'utf8'),
      host: '127.0.0.1',
      port: 8085,
    },
  });
});

after(async () => {
  if (testEnv) {
    await testEnv.cleanup();
  }
});

beforeEach(async () => {
  await testEnv.clearFirestore();
});

function ownerDb(uid = 'alice') {
  return testEnv.authenticatedContext(uid, { email: `${uid}@example.com` }).firestore();
}

function unauthDb() {
  return testEnv.unauthenticatedContext().firestore();
}

function baseProfile(uid = 'alice') {
  const now = new Date();
  return {
    userId: uid,
    displayName: 'Alice',
    email: `${uid}@example.com`,
    photoUrl: 'https://lh3.googleusercontent.com/avatar.png',
    createdAt: now,
    updatedAt: now,
    lastSyncedAt: now,
  };
}

function baseFavoriteTrack(uid = 'alice') {
  const now = new Date();
  return {
    userId: uid,
    trackId: 101,
    title: 'Night Drive',
    artist: 'Synth Wave',
    album: 'Neon City',
    durationMs: 215000,
    contentUri: 'https://cdn.example.com/night-drive.mp3',
    streamUrl: 'https://cdn.example.com/night-drive.mp3',
    downloadUrl: 'https://cdn.example.com/night-drive.mp3',
    artworkUrl: 'https://cdn.example.com/cover.jpg',
    sourceId: 'lmusic',
    sourceTrackId: 'lm_101',
    sourceName: 'LMusic',
    format: 'MP3',
    genre: 'Electronic',
    downloadable: true,
    live: false,
    createdAt: now,
    updatedAt: now,
  };
}

function baseFavoriteArtist(uid = 'alice') {
  const now = new Date();
  return {
    userId: uid,
    artistKey: 'synth wave',
    name: 'Synth Wave',
    artworkUrl: 'https://cdn.example.com/artist.jpg',
    genres: 'Electronic',
    sourceId: 'lmusic',
    sourceArtistId: 'art_1',
    playCount: 5,
    followed: true,
    createdAt: now,
    updatedAt: now,
  };
}

function baseRecentTrack(uid = 'alice') {
  const now = new Date();
  return {
    userId: uid,
    trackId: 101,
    title: 'Night Drive',
    artist: 'Synth Wave',
    album: 'Neon City',
    durationMs: 215000,
    contentUri: 'https://cdn.example.com/night-drive.mp3',
    sourceId: 'lmusic',
    sourceName: 'LMusic',
    format: 'MP3',
    playCount: 3,
    playedAtMs: Date.now(),
    live: false,
    createdAt: now,
    updatedAt: now,
  };
}

function basePlaylist(uid = 'alice') {
  const now = new Date();
  return {
    userId: uid,
    localPlaylistId: 2,
    name: 'Road Trip',
    systemFavorites: false,
    trackIds: [101, 202],
    createdAt: now,
    updatedAt: now,
  };
}

test('unauthenticated users cannot read or write any user document', async () => {
  const db = unauthDb();
  await assertFails(db.doc('users/alice').get());
  await assertFails(db.doc('users/alice').set(baseProfile('alice')));
  await assertFails(db.collection('users/alice/favorite_tracks').get());
  await assertFails(db.collection('users/alice/favorite_artists').get());
  await assertFails(db.collection('users/alice/recent_tracks').get());
  await assertFails(db.collection('users/alice/playlists').get());
});

test('owner can create, read, update, and delete own profile', async () => {
  const db = ownerDb('alice');
  const ref = db.doc('users/alice');
  const profile = baseProfile('alice');

  await assertSucceeds(ref.set(profile));
  await assertSucceeds(ref.get());
  await assertSucceeds(
    ref.update({
      displayName: 'Alice V',
      updatedAt: new Date(),
      lastSyncedAt: new Date(),
    }),
  );
  // Cannot alter createdAt
  await assertFails(
    ref.update({
      createdAt: new Date(Date.now() - 10000),
      updatedAt: new Date(),
    }),
  );
  // Cannot spoof userId
  await assertFails(
    ref.update({
      userId: 'bob',
      updatedAt: new Date(),
    }),
  );
  await assertSucceeds(ref.delete());
});

test('cross-user read/write isolation is strictly enforced', async () => {
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    await ctx.firestore().doc('users/alice').set(baseProfile('alice'));
    await ctx.firestore().doc('users/alice/favorite_tracks/t_p101').set(baseFavoriteTrack('alice'));
    await ctx.firestore().doc('users/alice/favorite_artists/art_1').set(baseFavoriteArtist('alice'));
    await ctx.firestore().doc('users/alice/recent_tracks/t_p101').set(baseRecentTrack('alice'));
    await ctx.firestore().doc('users/alice/playlists/pl_p2').set(basePlaylist('alice'));
  });

  const bob = ownerDb('bob');
  await assertFails(bob.doc('users/alice').get());
  await assertFails(bob.collection('users/alice/favorite_tracks').get());
  await assertFails(bob.collection('users/alice/favorite_artists').get());
  await assertFails(bob.collection('users/alice/recent_tracks').get());
  await assertFails(bob.collection('users/alice/playlists').get());
  await assertFails(bob.doc('users/alice/favorite_tracks/t_p999').set(baseFavoriteTrack('bob')));
  await assertFails(bob.doc('users/alice/playlists/pl_p2').delete());
});

test('favorite_tracks enforces schema bounds and immutability', async () => {
  const db = ownerDb('alice');
  const ref = db.doc('users/alice/favorite_tracks/t_p101');
  const valid = baseFavoriteTrack('alice');

  await assertSucceeds(ref.set(valid));
  await assertSucceeds(db.collection('users/alice/favorite_tracks').get());
  await assertSucceeds(ref.update({ title: 'Night Drive (Remaster)', updatedAt: new Date() }));

  // Reject negative duration or empty title or wrong owner
  await assertFails(db.doc('users/alice/favorite_tracks/t_p102').set({ ...valid, durationMs: -5 }));
  await assertFails(db.doc('users/alice/favorite_tracks/t_p103').set({ ...valid, title: '' }));
  await assertFails(db.doc('users/alice/favorite_tracks/t_p104').set({ ...valid, userId: 'bob' }));
  await assertFails(db.doc('users/alice/favorite_tracks/bad id!').set(valid));
  await assertFails(ref.update({ trackId: 999, updatedAt: new Date() }));
  await assertFails(ref.update({ extraField: 'nope', updatedAt: new Date() }));
});

test('favorite_artists enforces schema and owner isolation', async () => {
  const db = ownerDb('alice');
  const ref = db.doc('users/alice/favorite_artists/art_synth');
  await assertSucceeds(ref.set(baseFavoriteArtist('alice')));
  await assertSucceeds(db.collection('users/alice/favorite_artists').get());
  await assertSucceeds(ref.update({ playCount: 8, followed: false, updatedAt: new Date() }));
  await assertFails(ref.update({ artistKey: 'other', updatedAt: new Date() }));
  await assertFails(db.doc('users/alice/favorite_artists/art_bad').set({ ...baseFavoriteArtist('alice'), playCount: -1 }));
});

test('recent_tracks enforces schema and bounds', async () => {
  const db = ownerDb('alice');
  const ref = db.doc('users/alice/recent_tracks/t_p101');
  await assertSucceeds(ref.set(baseRecentTrack('alice')));
  await assertSucceeds(db.collection('users/alice/recent_tracks').get());
  await assertSucceeds(ref.update({ playCount: 4, playedAtMs: Date.now() + 1000, updatedAt: new Date() }));
  await assertFails(db.doc('users/alice/recent_tracks/t_p102').set({ ...baseRecentTrack('alice'), playCount: -2 }));
});

test('playlists enforces trackIds limit and systemFavorites immutability', async () => {
  const db = ownerDb('alice');
  const ref = db.doc('users/alice/playlists/pl_p2');
  await assertSucceeds(ref.set(basePlaylist('alice')));
  await assertSucceeds(ref.update({ name: 'Night Road', trackIds: [101], updatedAt: new Date() }));
  await assertFails(ref.update({ systemFavorites: true, updatedAt: new Date() }));
  await assertFails(ref.update({ localPlaylistId: 99, updatedAt: new Date() }));

  const tooMany = Array.from({ length: 501 }, (_, i) => i);
  await assertFails(db.doc('users/alice/playlists/pl_p3').set({ ...basePlaylist('alice'), trackIds: tooMany }));
});
