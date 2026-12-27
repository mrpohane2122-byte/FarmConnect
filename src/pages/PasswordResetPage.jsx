import { useState } from "react";
import { ArrowLeft, ArrowRight, CircleAlert, Sprout } from "lucide-react";
import { Link, useSearchParams } from "react-router-dom";
import { authApi } from "../api/client.js";

export default function PasswordResetPage({ mode }) {
  const [searchParams] = useSearchParams();
  const token = searchParams.get("token") || "";
  const [email, setEmail] = useState("");
  const [password, setPassword] = useState("");
  const [confirmPassword, setConfirmPassword] = useState("");
  const [error, setError] = useState("");
  const [message, setMessage] = useState("");
  const [busy, setBusy] = useState(false);

  const requestReset = async (event) => {
    event.preventDefault();
    setError("");
    setMessage("");
    setBusy(true);
    try {
      const { data } = await authApi.forgotPassword(email);
      setMessage(data.message);
    } catch (requestError) {
      setError(requestError.response?.data?.message || "We couldn’t request a password reset. Please try again.");
    } finally {
      setBusy(false);
    }
  };

  const submitReset = async (event) => {
    event.preventDefault();
    setError("");
    setMessage("");
    if (password !== confirmPassword) {
      setError("Those passwords don’t match.");
      return;
    }
    if (password.length < 10 || password.length > 72) {
      setError("Your password must be between 10 and 72 characters.");
      return;
    }
    setBusy(true);
    try {
      await authApi.resetPassword(token, password);
      setMessage("Your password was updated. You can now sign in.");
    } catch (requestError) {
      setError(requestError.response?.data?.message || "This reset link is invalid or has expired.");
    } finally {
      setBusy(false);
    }
  };

  return (
    <main className="auth-page auth-page-wide">
      <Link to="/" className="auth-back"><ArrowLeft size={16} /> Back to the marketplace</Link>
      <section className="auth-card auth-card-wide">
        <Link className="brand" to="/" aria-label="FarmConnect home">
          <span className="brand-mark"><Sprout size={21} strokeWidth={2.2} /></span>
          <span>farm<span>connect</span></span>
        </Link>
        {mode === "forgot" ? (
          <div className="auth-step">
            <p className="eyebrow">ACCOUNT RECOVERY</p>
            <h1>Reset your <em>password.</em></h1>
            <p className="auth-description">Enter your account email. We’ll prepare a secure reset link.</p>
            <form className="auth-form" onSubmit={requestReset}>
              <label className="form-field">
                <span>Email <i>*</i></span>
                <input name="email" type="email" value={email} onChange={(event) => setEmail(event.target.value)} required maxLength="254" autoComplete="email" placeholder="you@example.com" />
              </label>
              {error && <p className="auth-error" role="alert"><CircleAlert size={15} />{error}</p>}
              {message && <p className="auth-description" role="status">{message}</p>}
              <button className="button button-dark auth-submit" type="submit" disabled={busy}>
                {busy ? "Preparing reset…" : "Request reset"} <ArrowRight size={16} />
              </button>
            </form>
            <div className="auth-join-links"><Link to="/login">Back to sign in</Link></div>
          </div>
        ) : (
          <div className="auth-step">
            <p className="eyebrow">SECURE ACCOUNT RECOVERY</p>
            <h1>Choose a new <em>password.</em></h1>
            {!token ? (
              <p className="auth-error" role="alert"><CircleAlert size={15} />This reset link is missing its token.</p>
            ) : message ? (
              <p className="auth-description" role="status">{message}</p>
            ) : (
              <form className="auth-form" onSubmit={submitReset}>
                <label className="form-field">
                  <span>New password <i>*</i></span>
                  <input name="password" type="password" value={password} onChange={(event) => setPassword(event.target.value)} required minLength="10" maxLength="72" autoComplete="new-password" />
                </label>
                <label className="form-field">
                  <span>Confirm password <i>*</i></span>
                  <input name="confirmPassword" type="password" value={confirmPassword} onChange={(event) => setConfirmPassword(event.target.value)} required minLength="10" maxLength="72" autoComplete="new-password" />
                </label>
                {error && <p className="auth-error" role="alert"><CircleAlert size={15} />{error}</p>}
                <button className="button button-dark auth-submit" type="submit" disabled={busy}>
                  {busy ? "Updating password…" : "Update password"} <ArrowRight size={16} />
                </button>
              </form>
            )}
            <div className="auth-join-links"><Link to="/login">Back to sign in</Link></div>
          </div>
        )}
      </section>
      <p className="auth-footnote">Connecting farms directly to consumers.</p>
    </main>
  );
}
