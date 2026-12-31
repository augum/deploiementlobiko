import {
  createContext,
  useCallback,
  useContext,
  useEffect,
  useMemo,
  useState,
  type ReactNode,
} from "react";
import {
  authService,
  rolesOf,
  toAuthUser,
  type AuthUser,
  type RegisterPayload,
} from "./authService";
import { clearSession, getSession, isExpired, shouldRefresh } from "./session";

type Permission = "configuration" | "delete" | "edit";

interface AuthState {
  user: AuthUser | null;
  isAdmin: boolean;
  can: (p: Permission) => boolean;
  login: (login: string, password: string) => Promise<AuthUser>;
  register: (data: RegisterPayload) => Promise<AuthUser>;
  logout: () => void;
}

const Ctx = createContext<AuthState | null>(null);

export function AuthProvider({ children }: { children: ReactNode }) {
  const [user, setUser] = useState<AuthUser | null>(() => {
    const s = getSession();
    return s ? toAuthUser(s) : null;
  });
  const userId = user?.id;

  const expire = useCallback(() => {
    if (getSession()) sessionStorage.setItem("auth_expired", "1");
    clearSession();
    setUser(null);
  }, []);

  useEffect(() => {
    window.addEventListener("auth:expired", expire);
    return () => window.removeEventListener("auth:expired", expire);
  }, [expire]);

  // Prolonge la session à l'ouverture, puis à mi-vie du jeton ; déconnecte à
  // l'expiration même si l'utilisateur ne fait aucune action.
  useEffect(() => {
    if (userId == null) return;
    const refresh = () =>
      authService
        .refresh()
        .then((u) => u && setUser(u))
        .catch(() => {
          /* 401 : traité par le client API ; sinon la session reste valable jusqu'à son terme */
        });
    const check = () => {
      const s = getSession();
      if (!s || isExpired(s)) expire();
      else if (shouldRefresh(s)) refresh();
    };
    const s = getSession();
    if (s && Date.now() - s.receivedAt > 60_000) refresh();
    const id = window.setInterval(check, 30_000);
    const onVisible = () => document.visibilityState === "visible" && check();
    document.addEventListener("visibilitychange", onVisible);
    return () => {
      window.clearInterval(id);
      document.removeEventListener("visibilitychange", onVisible);
    };
  }, [userId, expire]);

  const value = useMemo<AuthState>(() => {
    const roles = rolesOf(user);
    const isAdmin = roles.includes("ADMIN");
    // Comme dans le backend, un compte sans rôle a les droits minimaux d'un patient.
    const isPatient = roles.length === 0 || roles.includes("PATIENT");
    return {
      user,
      isAdmin,
      // ADMIN : tout. PATIENT : consultation. Autres rôles : ni configuration ni suppression.
      can: (p) => isAdmin || (p === "edit" && !isPatient),
      login: async (l, p) => {
        const u = await authService.login(l, p);
        setUser(u);
        return u;
      },
      register: async (data) => {
        const u = await authService.register(data);
        setUser(u);
        return u;
      },
      logout: () => {
        authService.logout();
        setUser(null);
      },
    };
  }, [user]);

  return <Ctx.Provider value={value}>{children}</Ctx.Provider>;
}

export function useAuth() {
  const c = useContext(Ctx);
  if (!c) throw new Error("useAuth doit être utilisé dans AuthProvider");
  return c;
}
