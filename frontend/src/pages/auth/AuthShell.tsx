import type { ReactNode } from "react";
import { AlertCircle, Hospital } from "lucide-react";
import hero from "@/assets/login-hero.jpg";

/** Mise en page commune à la connexion et à l'inscription. */
export function AuthShell({ children }: { children: ReactNode }) {
  return (
    <div className="grid min-h-screen md:grid-cols-2">
      <aside className="relative hidden overflow-hidden md:block">
        <img
          src={hero}
          alt="Couloir d'hôpital"
          width={1024}
          height={1536}
          className="absolute inset-0 h-full w-full object-cover"
        />
        <div className="absolute inset-0 bg-gradient-to-br from-primary/40 via-foreground/60 to-foreground/90" />
        <div className="relative flex h-full flex-col justify-between p-12 text-primary-foreground">
          <div className="flex items-center gap-3">
            <div className="flex h-11 w-11 items-center justify-center rounded-xl bg-primary-foreground/15 backdrop-blur-sm ring-1 ring-primary-foreground/30">
              <Hospital className="h-5 w-5" />
            </div>
            <div>
              <span className="font-display text-lg font-bold tracking-tight">MediCare</span>
              <p className="text-xs text-primary-foreground/70">
                Console de gestion du réseau de santé
              </p>
            </div>
          </div>
          <div className="max-w-md space-y-5">
            <p className="text-sm font-medium uppercase tracking-[0.2em] text-primary-foreground/70">
              Bienvenue
            </p>
            <h2 className="font-display text-4xl font-extrabold leading-tight">
              Le réseau de santé, en un seul endroit.
            </h2>
            <p className="text-primary-foreground/85">
              Gérez médecins, hôpitaux, spécialités et banques de sang depuis une console unique et
              fiable.
            </p>
            <div className="h-1 w-16 rounded-full gradient-primary" />
          </div>
        </div>
      </aside>

      <main className="flex flex-col bg-gradient-to-b from-accent/40 to-background md:items-center md:justify-center md:p-12">
        <div className="relative overflow-hidden md:hidden">
          <img
            src={hero}
            alt="Couloir d'hôpital"
            width={1024}
            height={1536}
            className="absolute inset-0 h-full w-full object-cover"
          />
          <div className="absolute inset-0 bg-gradient-to-r from-primary/50 via-foreground/60 to-foreground/85" />
          <div className="relative flex items-center gap-3 p-5 text-primary-foreground">
            <div className="flex h-10 w-10 shrink-0 items-center justify-center rounded-xl bg-primary-foreground/15 backdrop-blur-sm ring-1 ring-primary-foreground/30">
              <Hospital className="h-5 w-5" />
            </div>
            <div>
              <span className="font-display font-bold tracking-tight">MediCare</span>
              <p className="text-xs text-primary-foreground/75">
                Le réseau de santé, en un seul endroit.
              </p>
            </div>
          </div>
        </div>
        {children}
      </main>
    </div>
  );
}

export function AuthAlert({ children }: { children: ReactNode }) {
  return (
    <div
      role="alert"
      className="flex gap-2 rounded-lg border border-destructive/30 bg-destructive/10 p-3 text-sm text-destructive"
    >
      <AlertCircle className="mt-0.5 h-4 w-4 shrink-0" /> {children}
    </div>
  );
}
