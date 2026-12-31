# React Native integration

> **The Lobiko app now has its own version** in `lobikoappMobile/src/auth` and `src/calls` (see its README): audio calls, in-app incoming calls, call history. It calls by `contactType` and `contactId`, so the first three warnings below are resolved there. This page remains useful for what the app does not include: push notifications (Firebase, Notifee) and video.

For the existing Lobiko app (React Native 0.82). The TypeScript files below were type-checked against the library versions listed here and against the app's own `apiClient`. **They have not been run on a phone.**

## Read this first

- **`Medecin.id` is not a user id.** `receiverId` must be the id of a `Utilisateur`. Doctors are not linked to user accounts yet, so passing `medecin.id` would call the wrong person. Decide how to map them before connecting `CallButton`.
- **The app has no login screen.** Calls need one, plus a sign-up screen. Use `login` and `register` below.
- **`src/utils/calling.ts` currently opens the phone dialer** (`tel:`). Do not use it for Lobiko calls. Its `setCallStrategy` is the place to plug in `startCall` once the mapping exists. Keep the dialer only for hospitals and blood banks, if you still want it there.

## 1. Install

```sh
npm install livekit-client@2.26.3 @livekit/react-native@3.2.0 @livekit/react-native-webrtc@150.2.0 \
  @stomp/stompjs@7.5.0 react-native-keychain@11.0.0 \
  @react-native-firebase/app@27.2.0 @react-native-firebase/messaging@27.2.0 @notifee/react-native@9.1.8
cd ios && pod install
```

Notifee's last release dates from December 2024. Test it on RN 0.82 first. `react-native-notify-kit` presents itself as a compatible, maintained replacement.

Follow the [Firebase setup](https://rnfirebase.io/) to add `google-services.json` (Android) and `GoogleService-Info.plist` (iOS).

## 2. Android

`AndroidManifest.xml`, with `xmlns:tools="http://schemas.android.com/tools"` on `<manifest>`:

```xml
<uses-permission android:name="android.permission.RECORD_AUDIO" />
<uses-permission android:name="android.permission.CAMERA" />
<uses-permission android:name="android.permission.MODIFY_AUDIO_SETTINGS" />
<uses-permission android:name="android.permission.BLUETOOTH_CONNECT" />
<uses-permission android:name="android.permission.POST_NOTIFICATIONS" />
<uses-permission android:name="android.permission.WAKE_LOCK" />
<uses-permission android:name="android.permission.USE_FULL_SCREEN_INTENT" />
<uses-permission android:name="android.permission.FOREGROUND_SERVICE" />
<uses-permission android:name="android.permission.FOREGROUND_SERVICE_MICROPHONE" />
<uses-permission android:name="android.permission.FOREGROUND_SERVICE_CAMERA" />
<uses-feature android:name="android.hardware.camera" android:required="false" />

<!-- inside <application> -->
<service
  android:name="app.notifee.core.ForegroundService"
  android:foregroundServiceType="microphone|camera"
  tools:replace="android:foregroundServiceType" />
```

`MainApplication.kt`, first line of `onCreate`:

```kotlin
import com.livekit.reactnative.LiveKitReactNative
import com.livekit.reactnative.audio.AudioType

LiveKitReactNative.setup(this, AudioType.CommunicationAudioType())
```

Do not add `CALL_PHONE`. Since Android 14, Google Play must approve full-screen notifications. Without approval the call appears as a normal high-priority notification.

## 3. iOS

`Info.plist`:

```xml
<key>NSMicrophoneUsageDescription</key>
<string>Lobiko utilise le micro pendant vos appels.</string>
<key>NSCameraUsageDescription</key>
<string>Lobiko utilise la caméra pendant vos appels vidéo.</string>
<key>UIBackgroundModes</key>
<array><string>audio</string><string>remote-notification</string></array>
```

Top of the `Podfile` (both lines are needed):

```ruby
source 'https://github.com/livekit/podspecs.git'
source 'https://cdn.cocoapods.org/'
```

`AppDelegate.mm`, first line of `didFinishLaunchingWithOptions`:

```objc
#import "LivekitReactNative.h"

[LivekitReactNative setup];
```

In Xcode, enable the Push Notifications capability.

**Limit on iOS:** a closed app shows a standard "Appel entrant" notification, not the system call screen. A ringing call screen requires PushKit and CallKit, with VoIP pushes sent directly to Apple. FCM cannot send those, and the backend does not support them yet.

## 4. Start-up

`index.js`:

```js
import { registerGlobals } from '@livekit/react-native';
import { registerBackgroundHandlers } from './src/calls/notifications';

registerGlobals();
registerBackgroundHandlers();
// then AppRegistry.registerComponent(...)
```

In `App.tsx`, call `restoreSession()` then `refreshSession()` at launch. When a session exists, wrap the navigator:

```tsx
<CallProvider>
  <NavigationContainer>{/* existing screens */}</NavigationContainer>
  <CallOverlay />
</CallProvider>
```

On logout, call `disablePush()` **before** `clearSession()`, otherwise the phone keeps ringing for the old account.

## 5. The six actions

```tsx
const { call, startCall, accept, reject, hangUp } = useCall();

await startCall(receiverId, 'Dr Diane', 'AUDIO'); // 1. audio call
await startCall(receiverId, 'Dr Diane', 'VIDEO'); // 2. video call
call?.phase === 'incoming';                       // 3. an incoming call is showing
await accept();                                   // 4. accept
await reject();                                   // 5. reject
await hangUp();                                   // 6. end, or cancel before the answer
```

`startCall` and `accept` throw the app's `ApiError`. Useful `status` values: 401 log in again, 403 not allowed, 409 busy, 410 expired, 429 too many calls, 503 service unavailable.

## 6. Behaviour to know

| Situation | What happens |
|---|---|
| App in the foreground | The WebSocket shows the call |
| App in the background or closed | Push notification, then `GET /calls/active` when the app opens |
| "Répondre" in the notification | Opens the app on the incoming call, where the user confirms |
| Background during a call (Android) | The foreground service keeps the microphone active |
| Background during a call (iOS) | The `audio` mode keeps sound active. The camera pauses |
| Short network loss | LiveKit reconnects by itself, shown as "Reconnexion…" |
| Long network loss | One attempt with a new token. After 30 s of absence the server ends the call |
| Notifications refused | Calls only ring while the app is open. Tell the user |
| Microphone refused | The call does not start. Send the user to `Linking.openSettings()` |

## 7. Files

### `src/auth/session.ts`

```ts
import * as Keychain from 'react-native-keychain';
import { apiClient } from '../api/client';

export interface Session {
  token: string;
  expiresAt: string;
  id: number;
  nom: string;
  prenom: string;
  role: string;
}

const SERVICE = 'lobiko.session';
let current: Session | null = null;

export const getSession = () => current;

const save = async (session: Session) => {
  current = session;
  await Keychain.setGenericPassword('session', JSON.stringify(session), {
    service: SERVICE,
    accessible: Keychain.ACCESSIBLE.AFTER_FIRST_UNLOCK_THIS_DEVICE_ONLY,
  });
  return session;
};

export const login = async (loginName: string, password: string) =>
  save((await apiClient.post<Session>('auth/login', { login: loginName, password })).data);

export const register = async (form: {
  nom: string;
  prenom: string;
  postnom?: string;
  login: string;
  password: string;
}) => save((await apiClient.post<Session>('auth/register', form)).data);

export const clearSession = async () => {
  current = null;
  await Keychain.resetGenericPassword({ service: SERVICE });
};

/** Call at start-up (and from the background push handler). */
export const restoreSession = async (): Promise<Session | null> => {
  if (!current) {
    const stored = await Keychain.getGenericPassword({ service: SERVICE });
    current = stored ? (JSON.parse(stored.password) as Session) : null;
  }
  if (current && new Date(current.expiresAt).getTime() <= Date.now()) {
    await clearSession();
  }
  return current;
};

/** Extends the session (7 days by default). Call when the app opens. */
export const refreshSession = async () =>
  save((await apiClient.post<Session>('auth/refresh')).data);

// Only the protected routes receive the token.
apiClient.interceptors.request.use(config => {
  if (current && /^(calls|auth\/refresh)/.test(config.url ?? '')) {
    config.headers.set('Authorization', `Bearer ${current.token}`);
  }
  return config;
});
```

### `src/calls/api.ts`

```ts
import { Platform } from 'react-native';
import { apiClient } from '../api/client';

export type CallType = 'AUDIO' | 'VIDEO';
export type CallStatus =
  | 'INITIATED' | 'RINGING' | 'ACCEPTED' | 'REJECTED' | 'IN_PROGRESS'
  | 'COMPLETED' | 'CANCELLED' | 'MISSED' | 'FAILED';

export interface CallAccess {
  callReference: string;
  callType: CallType;
  callStatus: CallStatus;
  roomName: string;
  livekitUrl: string;
  token: string;
  tokenExpiresAt: string;
  ringExpiresAt: string | null;
}

export interface CallDetails {
  callReference: string;
  callType: CallType;
  callStatus: CallStatus;
  direction: 'INCOMING' | 'OUTGOING';
  peerId: number;
  peerDisplayName: string;
  initiatedAt: string;
  durationSeconds: number | null;
  endReason: string | null;
}

const post = async <T>(path: string, body?: object) =>
  (await apiClient.post<T>(`calls/${path}`, body)).data;

export const callsApi = {
  initiate: (receiverId: number, callType: CallType) =>
    post<CallAccess>('initiate', { receiverId, callType }),
  accept: (ref: string) => post<CallAccess>(`${ref}/accept`),
  renewToken: (ref: string) => post<CallAccess>(`${ref}/token`),
  reject: (ref: string) => post<CallDetails>(`${ref}/reject`),
  cancel: (ref: string) => post<CallDetails>(`${ref}/cancel`),
  end: (ref: string) => post<CallDetails>(`${ref}/end`),
  get: async (ref: string) =>
    (await apiClient.get<CallDetails>(`calls/${ref}`)).data,
  active: async () => (await apiClient.get<CallDetails[]>('calls/active')).data,
  registerDevice: (token: string) =>
    post<void>('devices', { token, platform: Platform.OS === 'ios' ? 'IOS' : 'ANDROID' }),
  removeDevice: (token: string) =>
    post<void>('devices/remove', { token, platform: Platform.OS === 'ios' ? 'IOS' : 'ANDROID' }),
};
```

### `src/calls/events.ts`

```ts
import { Client } from '@stomp/stompjs';
import { API_BASE_URL } from '../api/config';
import { getSession } from '../auth/session';
import type { CallType } from './api';

export type CallEventName =
  | 'INCOMING_CALL' | 'CALL_ACCEPTED' | 'CALL_REJECTED' | 'CALL_CANCELLED'
  | 'CALL_ENDED' | 'CALL_MISSED' | 'PARTICIPANT_JOINED' | 'PARTICIPANT_LEFT';

export interface CallEvent {
  event: CallEventName;
  callReference: string;
  callType: CallType;
  callerId?: number;
  callerDisplayName?: string;
  ringExpiresAt?: string;
  endReason?: string;
  timestamp: string;
}

// https://host/api/ -> wss://host/ws/calls
const WS_URL = API_BASE_URL.replace(/^http/, 'ws').replace(/\/api\/$/, '/ws/calls');

/** @returns a function that closes the connection */
export const connectCallEvents = (
  onEvent: (event: CallEvent) => void,
  onConnected: () => void,
) => {
  const client = new Client({
    brokerURL: WS_URL,
    reconnectDelay: 3000,
    heartbeatIncoming: 10000,
    heartbeatOutgoing: 10000,
    // React Native's WebSocket cuts text frames at the NULL that ends a STOMP frame.
    forceBinaryWSFrames: true,
    appendMissingNULLonIncoming: true,
    // Read again on every reconnection, so a refreshed token is used.
    beforeConnect: async c => {
      c.connectHeaders = { Authorization: `Bearer ${getSession()?.token ?? ''}` };
    },
    onConnect: () => {
      client.subscribe('/user/queue/calls', message =>
        onEvent(JSON.parse(message.body) as CallEvent),
      );
      onConnected(); // events sent while offline are lost: resynchronise
    },
  });
  client.activate();
  return () => {
    client.deactivate();
  };
};
```

### `src/calls/permissions.ts`

```ts
import { Permission, PermissionsAndroid, Platform } from 'react-native';
import type { CallType } from './api';

/** iOS shows its own prompt when the microphone or camera is first used. */
export const requestCallPermissions = async (callType: CallType) => {
  if (Platform.OS !== 'android') {
    return true;
  }
  const { RECORD_AUDIO, CAMERA, BLUETOOTH_CONNECT } = PermissionsAndroid.PERMISSIONS;
  const required: Permission[] = callType === 'VIDEO' ? [RECORD_AUDIO, CAMERA] : [RECORD_AUDIO];
  const optional: Permission[] = Number(Platform.Version) >= 31 ? [BLUETOOTH_CONNECT] : [];
  const result = await PermissionsAndroid.requestMultiple([...required, ...optional]);
  return required.every(p => result[p] === PermissionsAndroid.RESULTS.GRANTED);
};
```

### `src/calls/notifications.ts`

```ts
import notifee, {
  AndroidCategory,
  AndroidForegroundServiceType,
  AndroidImportance,
  AndroidVisibility,
  AuthorizationStatus,
  EventType,
} from '@notifee/react-native';
import {
  getMessaging,
  getToken,
  onMessage,
  onTokenRefresh,
  setBackgroundMessageHandler,
} from '@react-native-firebase/messaging';
import { Platform } from 'react-native';
import { restoreSession } from '../auth/session';
import { callsApi } from './api';

const INCOMING_CHANNEL = 'incoming-calls';
const ONGOING_CHANNEL = 'ongoing-call';
const ONGOING_ID = 'ongoing-call';

type PushData = { event?: string; callReference?: string; callType?: string; ringExpiresAt?: string };

/** Android only: iOS already shows the alert sent by the server. */
const handlePush = async (data: PushData) => {
  if (Platform.OS !== 'android' || !data.callReference) {
    return;
  }
  if (data.event !== 'INCOMING_CALL') {
    await notifee.cancelNotification(data.callReference); // stop ringing
    return;
  }
  const remaining = new Date(data.ringExpiresAt ?? 0).getTime() - Date.now();
  if (remaining <= 0) {
    return; // delivered too late
  }
  // The push holds no name (privacy): it is read from the API.
  await restoreSession();
  const call = await callsApi.get(data.callReference).catch(() => null);
  if (call?.callStatus !== 'RINGING') {
    return;
  }
  await notifee.createChannel({
    id: INCOMING_CHANNEL,
    name: 'Appels entrants',
    importance: AndroidImportance.HIGH,
    visibility: AndroidVisibility.PRIVATE, // name hidden on the lock screen
    sound: 'default',
    vibration: true,
  });
  await notifee.displayNotification({
    id: data.callReference,
    title: call.peerDisplayName,
    body: call.callType === 'VIDEO' ? 'Appel vidéo entrant' : 'Appel audio entrant',
    data: { callReference: data.callReference },
    android: {
      channelId: INCOMING_CHANNEL,
      category: AndroidCategory.CALL,
      importance: AndroidImportance.HIGH,
      ongoing: true,
      loopSound: true,
      timeoutAfter: remaining,
      pressAction: { id: 'open', launchActivity: 'default' },
      fullScreenAction: { id: 'open', launchActivity: 'default' },
      actions: [
        { title: 'Refuser', pressAction: { id: 'reject' } },
        { title: 'Répondre', pressAction: { id: 'accept', launchActivity: 'default' } },
      ],
    },
  });
};

/** Call once in index.js, before AppRegistry.registerComponent. */
export const registerBackgroundHandlers = () => {
  setBackgroundMessageHandler(getMessaging(), message => handlePush(message.data as PushData));
  notifee.onBackgroundEvent(async ({ type, detail }) => {
    const ref = detail.notification?.data?.callReference;
    if (type === EventType.ACTION_PRESS && detail.pressAction?.id === 'reject' && ref) {
      await restoreSession();
      await callsApi.reject(String(ref)).catch(() => undefined);
      await notifee.cancelNotification(String(ref));
    }
    // "open" and "accept" start the app: it then finds the call with callsApi.active().
  });
  // Keeps the microphone alive while the app is in the background.
  notifee.registerForegroundService(() => new Promise(() => undefined));
};

/** Call after login. @returns a function that removes the listeners */
export const enablePush = async () => {
  const settings = await notifee.requestPermission();
  if (settings.authorizationStatus < AuthorizationStatus.AUTHORIZED) {
    return () => undefined; // calls then ring only while the app is open
  }
  const messaging = getMessaging();
  await callsApi.registerDevice(await getToken(messaging));
  const stopRefresh = onTokenRefresh(messaging, token => {
    callsApi.registerDevice(token).catch(() => undefined);
  });
  // In the foreground the WebSocket already shows the call screen.
  const stopMessages = onMessage(messaging, () => undefined);
  return () => {
    stopRefresh();
    stopMessages();
  };
};

/** Call before clearSession(): otherwise this phone keeps ringing for the old account. */
export const disablePush = async () => {
  await callsApi.removeDevice(await getToken(getMessaging()));
};

export const dismissIncoming = (ref: string) => notifee.cancelNotification(ref);

export const showOngoingCall = async (peerName: string, video: boolean) => {
  if (Platform.OS !== 'android') {
    return;
  }
  await notifee.createChannel({ id: ONGOING_CHANNEL, name: 'Appel en cours', importance: AndroidImportance.LOW });
  const types = [AndroidForegroundServiceType.FOREGROUND_SERVICE_TYPE_MICROPHONE];
  if (video) {
    types.push(AndroidForegroundServiceType.FOREGROUND_SERVICE_TYPE_CAMERA);
  }
  await notifee.displayNotification({
    id: ONGOING_ID,
    title: 'Appel en cours',
    body: peerName,
    android: {
      channelId: ONGOING_CHANNEL,
      asForegroundService: true,
      foregroundServiceTypes: types,
      ongoing: true,
      pressAction: { id: 'open', launchActivity: 'default' },
    },
  });
};

export const hideOngoingCall = async () => {
  if (Platform.OS === 'android') {
    await notifee.stopForegroundService();
    await notifee.cancelNotification(ONGOING_ID);
  }
};
```

### `src/calls/CallProvider.tsx`

```tsx
import React, { createContext, useCallback, useContext, useEffect, useMemo, useRef, useState } from 'react';
import { AppState } from 'react-native';
import { AndroidAudioTypePresets, AudioSession } from '@livekit/react-native';
import { DisconnectReason, LocalVideoTrack, Room, RoomEvent, Track } from 'livekit-client';
import { CallAccess, callsApi, CallType } from './api';
import { CallEvent, connectCallEvents } from './events';
import { dismissIncoming, enablePush, hideOngoingCall, showOngoingCall } from './notifications';
import { requestCallPermissions } from './permissions';

export type CallPhase = 'incoming' | 'outgoing' | 'connected' | 'reconnecting';

export interface CurrentCall {
  ref: string;
  type: CallType;
  peerName: string;
  phase: CallPhase;
}

interface CallContextValue {
  call: CurrentCall | null;
  room: Room | null;
  startCall: (receiverId: number, peerName: string, type: CallType) => Promise<void>;
  accept: () => Promise<void>;
  reject: () => Promise<void>;
  hangUp: () => Promise<void>;
  setMicrophone: (enabled: boolean) => Promise<void>;
  setCamera: (enabled: boolean) => Promise<void>;
  switchCamera: () => Promise<void>;
}

const CallContext = createContext<CallContextValue | null>(null);

export const useCall = () => {
  const value = useContext(CallContext);
  if (!value) {
    throw new Error('useCall must be used inside CallProvider');
  }
  return value;
};

/** Mount it only when a user is logged in, around the navigator. */
export const CallProvider = ({ children }: { children: React.ReactNode }) => {
  const [call, setCall] = useState<CurrentCall | null>(null);
  const [room, setRoom] = useState<Room | null>(null);
  const callRef = useRef<CurrentCall | null>(null);
  const roomRef = useRef<Room | null>(null);
  const facing = useRef<'user' | 'environment'>('user');

  const update = useCallback((next: CurrentCall | null) => {
    callRef.current = next;
    setCall(next);
  }, []);

  /** Leaves the room and releases the microphone, the camera and the audio session. */
  const cleanUp = useCallback(async () => {
    const ref = callRef.current?.ref;
    const active = roomRef.current;
    roomRef.current = null;
    setRoom(null);
    update(null);
    if (ref) {
      await dismissIncoming(ref);
    }
    if (active) {
      active.removeAllListeners();
      await active.disconnect();
      await AudioSession.stopAudioSession();
    }
    await hideOngoingCall();
  }, [update]);

  const join = useCallback(
    async (access: CallAccess, peerName: string) => {
      const video = access.callType === 'VIDEO';
      await AudioSession.configureAudio({
        android: {
          audioTypeOptions: AndroidAudioTypePresets.communication,
          preferredOutputList: video
            ? ['bluetooth', 'headset', 'speaker']
            : ['bluetooth', 'headset', 'earpiece'],
        },
        ios: { defaultOutput: video ? 'speaker' : 'earpiece' },
      });
      await AudioSession.startAudioSession();

      const next = new Room({ adaptiveStream: { pixelDensity: 'screen' }, dynacast: true });
      const setPhase = (phase: CallPhase) => {
        if (callRef.current?.ref === access.callReference) {
          update({ ...callRef.current, phase });
        }
      };
      next.on(RoomEvent.ParticipantConnected, () => setPhase('connected'));
      next.on(RoomEvent.Reconnecting, () => setPhase('reconnecting'));
      next.on(RoomEvent.Reconnected, () =>
        setPhase(next.remoteParticipants.size > 0 ? 'connected' : 'outgoing'),
      );
      next.on(RoomEvent.Disconnected, async reason => {
        if (roomRef.current !== next) {
          return;
        }
        if (reason === DisconnectReason.ROOM_DELETED) {
          await cleanUp(); // the server ended the call
          return;
        }
        // LiveKit gave up reconnecting: one last try with a new token, valid while the call is active.
        try {
          const renewed = await callsApi.renewToken(access.callReference);
          await next.connect(renewed.livekitUrl, renewed.token);
          await next.localParticipant.setMicrophoneEnabled(true);
        } catch {
          await cleanUp();
        }
      });
      roomRef.current = next;
      setRoom(next);

      await next.connect(access.livekitUrl, access.token);
      if (roomRef.current !== next) {
        await next.disconnect(); // cancelled while connecting
        return;
      }
      await next.localParticipant.setMicrophoneEnabled(true);
      if (video) {
        await next.localParticipant.setCameraEnabled(true, { facingMode: facing.current });
      }
      if (next.remoteParticipants.size > 0) {
        setPhase('connected');
      }
      await showOngoingCall(peerName, video);
    },
    [cleanUp, update],
  );

  // 1 and 2. Audio or video call
  const startCall = useCallback(
    async (receiverId: number, peerName: string, type: CallType) => {
      if (callRef.current || !(await requestCallPermissions(type))) {
        return;
      }
      const access = await callsApi.initiate(receiverId, type); // throws ApiError (409 = busy)
      update({ ref: access.callReference, type, peerName, phase: 'outgoing' });
      try {
        await join(access, peerName);
      } catch (error) {
        await callsApi.cancel(access.callReference).catch(() => undefined);
        await cleanUp();
        throw error;
      }
    },
    [cleanUp, join, update],
  );

  // 4. Accept
  const accept = useCallback(async () => {
    const incoming = callRef.current;
    if (incoming?.phase !== 'incoming') {
      return;
    }
    if (!(await requestCallPermissions(incoming.type))) {
      return;
    }
    await dismissIncoming(incoming.ref);
    try {
      const access = await callsApi.accept(incoming.ref); // 410 = expired
      update({ ...incoming, phase: 'connected' });
      await join(access, incoming.peerName);
    } catch (error) {
      await callsApi.end(incoming.ref).catch(() => undefined);
      await cleanUp();
      throw error;
    }
  }, [cleanUp, join, update]);

  // 5. Reject
  const reject = useCallback(async () => {
    const ref = callRef.current?.ref;
    if (ref) {
      await callsApi.reject(ref).catch(() => undefined);
      await cleanUp();
    }
  }, [cleanUp]);

  // 6. Hang up: cancel before the answer, end after it
  const hangUp = useCallback(async () => {
    const current = callRef.current;
    if (!current) {
      return;
    }
    const first = current.phase === 'outgoing' ? callsApi.cancel : callsApi.end;
    const second = current.phase === 'outgoing' ? callsApi.end : callsApi.cancel;
    // The other side may answer at the same instant: the second request covers that case.
    await first(current.ref).catch(() => second(current.ref)).catch(() => undefined);
    await cleanUp();
  }, [cleanUp]);

  const setMicrophone = useCallback(async (enabled: boolean) => {
    await roomRef.current?.localParticipant.setMicrophoneEnabled(enabled);
  }, []);

  const setCamera = useCallback(async (enabled: boolean) => {
    await roomRef.current?.localParticipant.setCameraEnabled(enabled, { facingMode: facing.current });
  }, []);

  const switchCamera = useCallback(async () => {
    const track = roomRef.current?.localParticipant.getTrackPublication(Track.Source.Camera)?.track;
    if (track instanceof LocalVideoTrack) {
      facing.current = facing.current === 'user' ? 'environment' : 'user';
      await track.restartTrack({ facingMode: facing.current });
    }
  }, []);

  /** Finds a call received while the app was closed, or drops one that ended meanwhile. */
  const synchronise = useCallback(async () => {
    const active = await callsApi.active().catch(() => null);
    if (!active) {
      return;
    }
    const current = callRef.current;
    if (current && !active.some(c => c.callReference === current.ref)) {
      await cleanUp();
    }
    const ringing = active.find(c => c.callStatus === 'RINGING' && c.direction === 'INCOMING');
    if (ringing && !callRef.current) {
      update({
        ref: ringing.callReference,
        type: ringing.callType,
        peerName: ringing.peerDisplayName,
        phase: 'incoming',
      });
    }
  }, [cleanUp, update]);

  useEffect(() => {
    // 3. Incoming call, and changes made by the other side
    const onEvent = async (event: CallEvent) => {
      const current = callRef.current;
      if (event.event === 'INCOMING_CALL') {
        if (!current) {
          update({
            ref: event.callReference,
            type: event.callType,
            peerName: event.callerDisplayName ?? '',
            phase: 'incoming',
          });
        }
        return;
      }
      if (current?.ref !== event.callReference) {
        return;
      }
      switch (event.event) {
        case 'CALL_ACCEPTED':
          if (current.phase === 'incoming') {
            await cleanUp(); // answered on another device
          }
          break;
        case 'CALL_REJECTED':
        case 'CALL_CANCELLED':
        case 'CALL_MISSED':
        case 'CALL_ENDED':
          await cleanUp();
          break;
        case 'PARTICIPANT_LEFT':
          update({ ...current, phase: 'reconnecting' }); // the server ends the call after 30 s
          break;
        case 'PARTICIPANT_JOINED':
          update({ ...current, phase: 'connected' });
          break;
      }
    };
    const disconnect = connectCallEvents(onEvent, synchronise);
    const appState = AppState.addEventListener('change', state => {
      if (state === 'active') {
        synchronise();
      }
    });
    let stopPush = () => undefined as void;
    let mounted = true;
    enablePush()
      .then(stop => {
        if (mounted) {
          stopPush = stop;
        } else {
          stop();
        }
      })
      .catch(() => undefined);
    return () => {
      mounted = false;
      disconnect();
      appState.remove();
      stopPush();
      cleanUp();
    };
  }, [cleanUp, synchronise, update]);

  const value = useMemo(
    () => ({ call, room, startCall, accept, reject, hangUp, setMicrophone, setCamera, switchCamera }),
    [call, room, startCall, accept, reject, hangUp, setMicrophone, setCamera, switchCamera],
  );
  return <CallContext.Provider value={value}>{children}</CallContext.Provider>;
};
```

### `src/calls/CallOverlay.tsx`

```tsx
import React from 'react';
import { Button, Modal, StyleSheet, Text, View } from 'react-native';
import {
  isTrackReference,
  RoomContext,
  useLocalParticipant,
  useTracks,
  VideoTrack,
} from '@livekit/react-native';
import { Track } from 'livekit-client';
import { useCall } from './CallProvider';

const LABELS = {
  incoming: 'Appel entrant',
  outgoing: 'Appel en cours…',
  connected: 'Connecté',
  reconnecting: 'Reconnexion…',
};

/** Place it once, next to the navigator: it covers any screen during a call. */
export const CallOverlay = () => {
  const { call, room, accept, reject, hangUp } = useCall();
  if (!call) {
    return null;
  }
  return (
    <Modal visible animationType="slide" onRequestClose={() => undefined}>
      <View style={styles.screen}>
        {room && call.type === 'VIDEO' && (
          <RoomContext.Provider value={room}>
            <Videos />
          </RoomContext.Provider>
        )}
        <Text style={styles.name}>{call.peerName}</Text>
        <Text style={styles.status}>{LABELS[call.phase]}</Text>
        {call.phase === 'incoming' ? (
          <View style={styles.row}>
            <Button title="Refuser" color="#c62828" onPress={reject} />
            <Button title="Répondre" onPress={() => accept().catch(() => undefined)} />
          </View>
        ) : (
          <>
            {room && (
              <RoomContext.Provider value={room}>
                <Controls video={call.type === 'VIDEO'} />
              </RoomContext.Provider>
            )}
            <Button title="Raccrocher" color="#c62828" onPress={hangUp} />
          </>
        )}
      </View>
    </Modal>
  );
};

const Videos = () => {
  const tracks = useTracks([Track.Source.Camera]).filter(isTrackReference);
  return (
    <View style={styles.videos}>
      {tracks.map(track => (
        <VideoTrack
          key={track.publication.trackSid}
          trackRef={track}
          mirror={track.participant.isLocal}
          style={styles.video}
        />
      ))}
    </View>
  );
};

const Controls = ({ video }: { video: boolean }) => {
  const { setMicrophone, setCamera, switchCamera } = useCall();
  const { isMicrophoneEnabled, isCameraEnabled } = useLocalParticipant();
  return (
    <View style={styles.row}>
      <Button
        title={isMicrophoneEnabled ? 'Couper le micro' : 'Activer le micro'}
        onPress={() => setMicrophone(!isMicrophoneEnabled)}
      />
      {video && (
        <>
          <Button
            title={isCameraEnabled ? 'Couper la caméra' : 'Activer la caméra'}
            onPress={() => setCamera(!isCameraEnabled)}
          />
          <Button title="Changer de caméra" onPress={switchCamera} />
        </>
      )}
    </View>
  );
};

const styles = StyleSheet.create({
  screen: { flex: 1, padding: 24, gap: 16, justifyContent: 'flex-end', backgroundColor: '#101418' },
  videos: { flex: 1, gap: 8 },
  video: { flex: 1 },
  name: { color: '#fff', fontSize: 24, textAlign: 'center' },
  status: { color: '#cfd8dc', textAlign: 'center' },
  row: { flexDirection: 'row', justifyContent: 'space-evenly', flexWrap: 'wrap', gap: 8 },
});
```
