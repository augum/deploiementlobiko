import { useEffect, useState } from "react";
import { Link, Navigate, useLocation, useNavigate } from "react-router-dom";
import { Eye, EyeOff, Loader2 } from "lucide-react";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import { useAuth } from "@/auth/AuthContext";
import { authErrorMessage } from "@/auth/authService";
import { AuthAlert, AuthShell } from "./AuthShell";

export function Login() {
  const { user, login } = useAuth();
  const navigate = useNavigate();
  const location = useLocation();
  const from = (location.state as { from?: string } | null)?.from || "/";
  const [l, setL] = useState("");
  const [p, setP] = useState("");
  const [show, setShow] = useState(false);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState("");

  useEffect(() => {
    if (sessionStorage.getItem("auth_expired")) {
      sessionStorage.removeItem("auth_expired");
      setError("Votre session a expiré. Veuillez vous reconnecter.");
    }
  }, []);

  if (user) return <Navigate to={from} replace />;

  const submit = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!l.trim() || !p) {
      setError("Veuillez saisir votre login et votre mot de passe.");
      return;
    }
    setLoading(true);
    setError("");
    try {
      await login(l.trim(), p);
      navigate(from, { replace: true });
    } catch (err) {
      setError(await authErrorMessage(err));
    } finally {
      setLoading(false);
    }
  };

  return (
    <AuthShell>
      <form
        onSubmit={submit}
        className="mx-auto w-full max-w-sm flex-1 content-center space-y-6 p-6"
        noValidate
      >
        <div className="space-y-1">
          <h1 className="text-3xl font-bold">Bienvenue</h1>
          <p className="text-muted-foreground">Connectez-vous à votre compte.</p>
        </div>

        {error && <AuthAlert>{error}</AuthAlert>}

        <div className="space-y-1.5">
          <Label htmlFor="login">Login</Label>
          <Input
            id="login"
            maxLength={255}
            autoComplete="username"
            autoFocus
            value={l}
            onChange={(e) => setL(e.target.value)}
          />
        </div>
        <div className="space-y-1.5">
          <Label htmlFor="password">Mot de passe</Label>
          <div className="relative">
            <Input
              id="password"
              maxLength={255}
              type={show ? "text" : "password"}
              autoComplete="current-password"
              value={p}
              onChange={(e) => setP(e.target.value)}
              className="pr-10"
            />
            <button
              type="button"
              onClick={() => setShow((s) => !s)}
              aria-label={show ? "Masquer le mot de passe" : "Afficher le mot de passe"}
              className="absolute inset-y-0 right-0 flex w-10 items-center justify-center text-muted-foreground hover:text-foreground"
            >
              {show ? <EyeOff className="h-4 w-4" /> : <Eye className="h-4 w-4" />}
            </button>
          </div>
        </div>
        <Button type="submit" className="w-full" disabled={loading}>
          {loading && <Loader2 className="mr-2 h-4 w-4 animate-spin" />}
          Se connecter
        </Button>
        <p className="text-center text-sm text-muted-foreground">
          Pas encore de compte ?{" "}
          <Link to="/inscription" className="font-medium text-primary hover:underline">
            Créer un compte patient
          </Link>
        </p>
      </form>
    </AuthShell>
  );
}
