import {
  createContext,
  useContext,
  useEffect,
  useMemo,
  useState,
  useSyncExternalStore,
  type ReactNode,
} from "react";
import { toast } from "sonner";
import { callErrorMessage, CallManager, type CallSnapshot } from "./callManager";
import type { CallType } from "./services/callService";

interface CallsState extends CallSnapshot {
  startCall: (receiverId: number, peerName: string, type: CallType) => void;
  accept: () => void;
  resume: () => void;
  ignore: () => void;
  hangUp: () => void;
  setMicrophone: (on: boolean) => void;
  setCamera: (on: boolean) => void;
  unblockAudio: () => void;
  /** À attendre avant la déconnexion : raccroche l'appel éventuel. */
  leave: () => Promise<void>;
}

const Ctx = createContext<CallsState | null>(null);

const notify = (action: Promise<unknown>) =>
  void action.catch((e) => toast.error(callErrorMessage(e)));

/** À monter uniquement quand un utilisateur est connecté. */
export function CallProvider({ children }: { children: ReactNode }) {
  const [manager] = useState(() => new CallManager());
  const snapshot = useSyncExternalStore(manager.subscribe, manager.getSnapshot);

  useEffect(() => {
    manager.open();
    return () => manager.close();
  }, [manager]);

  const actions = useMemo(
    () => ({
      startCall: (receiverId: number, peerName: string, type: CallType) =>
        notify(manager.start(receiverId, peerName, type)),
      accept: () => notify(manager.accept()),
      resume: () => notify(manager.resume()),
      ignore: () => manager.ignore(),
      hangUp: () => notify(manager.hangUp()),
      setMicrophone: (on: boolean) => notify(manager.setMicrophone(on)),
      setCamera: (on: boolean) => notify(manager.setCamera(on)),
      unblockAudio: () => notify(manager.unblockAudio()),
      leave: async () => {
        if (manager.busy) await manager.hangUp();
      },
    }),
    [manager],
  );

  const value = useMemo(() => ({ ...snapshot, ...actions }), [snapshot, actions]);
  return <Ctx.Provider value={value}>{children}</Ctx.Provider>;
}

export function useCalls() {
  const c = useContext(Ctx);
  if (!c) throw new Error("useCalls doit être utilisé dans CallProvider");
  return c;
}
