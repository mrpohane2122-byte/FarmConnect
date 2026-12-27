import { useState } from "react";
import { ArrowLeft, ArrowRight, CircleAlert, Sprout } from "lucide-react";
import { Link, useNavigate, useSearchParams } from "react-router-dom";
import { authApi, saveSession } from "../api/client.js";

export default function EmailVerificationPage() {
  const [searchParams] = useSearchParams();
  const navigate = useNavigate();
  const token = searchParams.get("token") || "";
  const [email, setEmail] = useState(searchParams.get("email") || "");
  const [error, setError] = useState("");
  const [message, setMessage] = useState("");
  const [verification, setVerification] = useState(null);
  const [busy, setBusy] = useState(false);

  const submit = async (event) => {
    event.preventDefault();
    setError("");
    setMessage("");
    setBusy(true);
    try {
      if (token) {
        const { data } = await authApi.verifyEmail(token);
        setVerification(data);
        setMessage(data.message);
        if (data.status === "PENDING_APPROVAL") {
          saveSession({ role: data.role, status: data.status });
        }
      } else {
        const { data } = await authApi.requestEmailVerification(email);
        setMessage(data.message);
      }
    } catch (requestError) {
      setError(requestError.response?.data?.message || "We couldn’t verify your email. Please try again.");
    } finally {
      setBusy(false);
    }
  };

  const pendingRoute = verification?.role === "FARMER"
    ? "/farmer/pending"
    : verification?.role === "DELIVERY_PARTNER"
      ? "/delivery-partner/pending"
      : null;

  return (
    <main className="auth-page auth-page-wide">
      <Link to="/" className="auth-back"><ArrowLeft size={16} /> Back to the marketplace</Link>
      <section className="auth-card auth-card-wide">
        <Link className="brand" to="/" aria-label="FarmConnect home">
          <span className="brand-mark"><Sprout size={21} strokeWidth={2.2} /></span>
          <span>farm<span>connect</span></span>
        </Link>
        <div className="auth-step">
          <p className="eyebrow">ACCOUNT SECURITY</p>
          <h1>{token ? <>Verify your <em>email.</em></> : <>Email <em>verification.</em></>}</h1>
          {verification ? (
            <>
              <p className="auth-description" role="status">{message}</p>
              {pendingRoute ? (
                <button className="button button-dark auth-submit" onClick={() => navigate(pendingRoute, { replace: true })}>
                  View application status <ArrowRight size={16} />
                </button>
              ) : (
                <Link className="button button-dark auth-submit" to="/login">
                  Continue to sign in <ArrowRight size={16} />
                </Link>
              )}
            </>
          ) : (
            <>
              <p className="auth-description">
                {token
                  ? "Confirm your email address to activate your FarmConnect account."
                  : "Enter your account email and we’ll send a fresh verification link if your account needs one."}
              </p>
              <form className="auth-form" onSubmit={submit}>
                {token ? null : (
                  <label className="form-field">
                    <span>Email <i>*</i></span>
                    <input
                      name="email"
                      type="email"
                      value={email}
                      onChange={(event) => setEmail(event.target.value)}
                      required
                      maxLength="254"
                      autoComplete="email"
                      placeholder="you@example.com"
                    />
                  </label>
                )}
                {error && <p className="auth-error" role="alert"><CircleAlert size={15} />{error}</p>}
                {message && <p className="auth-description" role="status">{message}</p>}
                <button className="button button-dark auth-submit" type="submit" disabled={busy}>
                  {busy ? "Please wait…" : token ? "Verify email" : "Send verification link"} <ArrowRight size={16} />
                </button>
              </form>
            </>
          )}
          <div className="auth-join-links"><Link to="/login">Back to sign in</Link></div>
        </div>
      </section>
      <p className="auth-footnote">Connecting farms directly to consumers.</p>
    </main>
  );
}
