import { useState } from "react";
import { Link, Navigate } from "react-router-dom";
import { Loader2 } from "lucide-react";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import { useAuth } from "@/auth/AuthContext";
import { authErrorMessage } from "@/auth/authService";
import { AuthAlert, AuthShell } from "./AuthShell";

const empty = { nom: "", postnom: "", prenom: "", login: "", password: "", confirm: "" };
type Field = keyof typeof empty;

// Mêmes règles que RegisterRequestDto ; BCrypt limite le mot de passe à 72 octets.
function validate(f: typeof empty) {
  const err: Partial<Record<Field, string>> = {};
  if (!f.nom.trim()) err.nom = "Le nom est obligatoire.";
  if (!f.prenom.trim()) err.prenom = "Le prénom est obligatoire.";
  if (f.login.trim().length < 3) err.login = "Le login doit contenir au moins 3 caractères.";
  if (!f.password.trim() || f.password.length < 8)
    err.password = "Le mot de passe doit contenir au moins 8 caractères.";
  else if (new TextEncoder().encode(f.password).length > 72)
    err.password = "Le mot de passe est trop long.";
  if (f.confirm !== f.password) err.confirm = "Les mots de passe ne correspondent pas.";
  return err;
}

export function Register() {
  const { user, register } = useAuth();
  const [f, setF] = useState(empty);
  const [errors, setErrors] = useState<Partial<Record<Field, string>>>({});
  const [error, setError] = useState("");
  const [loading, setLoading] = useState(false);

  if (user) return <Navigate to="/" replace />;

  const submit = async (e: React.FormEvent) => {
    e.preventDefault();
    const err = validate(f);
    setErrors(err);
    setError("");
    if (Object.keys(err).length) return;
    setLoading(true);
    try {
      await register({
        nom: f.nom.trim(),
        postnom: f.postnom.trim() || undefined,
        prenom: f.prenom.trim(),
        login: f.login.trim(),
        password: f.password,
      });
    } catch (e) {
      setError(await authErrorMessage(e));
    } finally {
      setLoading(false);
    }
  };

  const field = (k: Field, label: string, autoComplete: string, type = "text") => (
    <div className="space-y-1.5">
      <Label htmlFor={k}>{label}</Label>
      <Input
        id={k}
        type={type}
        maxLength={type === "password" ? undefined : 100}
        autoComplete={autoComplete}
        value={f[k]}
        aria-invalid={!!errors[k]}
        onChange={(e) => {
          setF((p) => ({ ...p, [k]: e.target.value }));
          setErrors((p) => ({ ...p, [k]: undefined }));
        }}
      />
      {errors[k] && <p className="text-sm text-destructive">{errors[k]}</p>}
    </div>
  );

  return (
    <AuthShell>
      <form
        onSubmit={submit}
        className="mx-auto w-full max-w-sm flex-1 content-center space-y-4 p-6"
        noValidate
      >
        <div className="space-y-1">
          <h1 className="text-3xl font-bold">Créer un compte</h1>
          <p className="text-muted-foreground">Compte patient.</p>
        </div>
        {error && <AuthAlert>{error}</AuthAlert>}
        <div className="grid gap-4 sm:grid-cols-2">
          {field("nom", "Nom *", "family-name")}
          {field("prenom", "Prénom *", "given-name")}
        </div>
        {field("postnom", "Postnom", "additional-name")}
        {field("login", "Login *", "username")}
        {field("password", "Mot de passe * (8 caractères min.)", "new-password", "password")}
        {field("confirm", "Confirmer le mot de passe *", "new-password", "password")}
        <Button type="submit" className="w-full" disabled={loading}>
          {loading && <Loader2 className="mr-2 h-4 w-4 animate-spin" />}
          Créer mon compte
        </Button>
        <p className="text-center text-sm text-muted-foreground">
          Déjà inscrit ?{" "}
          <Link to="/connexion" className="font-medium text-primary hover:underline">
            Se connecter
          </Link>
        </p>
      </form>
    </AuthShell>
  );
}
