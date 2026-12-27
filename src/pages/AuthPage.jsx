import { useCallback, useEffect, useRef, useState } from "react";
import {
  ArrowLeft,
  ArrowRight,
  CheckCircle2,
  CircleAlert,
  LoaderCircle,
  Sprout,
  ShoppingBag,
  Tractor,
  Truck,
} from "lucide-react";
import { Link, useNavigate, useSearchParams } from "react-router-dom";
import { authApi, saveSession } from "../api/client.js";

const GOOGLE_CLIENT_ID = import.meta.env.VITE_GOOGLE_CLIENT_ID || "";
let googleInitialized = false;
let googleSignInCallback;

const emptyForm = {
  name: "",
  email: "",
  phone: "",
  password: "",
  confirmPassword: "",
  address: "",
  city: "",
  pincode: "",
  farmName: "",
  farmAddress: "",
  village: "",
  district: "",
  state: "",
  farmSize: "",
  primaryCrops: "",
  aadhaarNumber: "",
  farmLicense: "",
};

function Logo() {
  return (
    <Link className="brand" to="/" aria-label="FarmConnect home">
      <span className="brand-mark"><Sprout size={21} strokeWidth={2.2} /></span>
      <span>farm<span>connect</span></span>
    </Link>
  );
}

function GoogleSignIn({ onCredential, disabled }) {
  const containerRef = useRef(null);

  useEffect(() => {
    if (!GOOGLE_CLIENT_ID || !containerRef.current) return undefined;
    let timer;
    const renderGoogleButton = () => {
      if (!window.google?.accounts?.id || !containerRef.current) {
        timer = window.setTimeout(renderGoogleButton, 150);
        return;
      }
      containerRef.current.replaceChildren();
      googleSignInCallback = onCredential;
      if (!googleInitialized) {
        window.google.accounts.id.initialize({
          client_id: GOOGLE_CLIENT_ID,
          callback: (response) => googleSignInCallback?.(response.credential),
        });
        googleInitialized = true;
      }
      window.google.accounts.id.renderButton(containerRef.current, {
        theme: "outline",
        size: "large",
        shape: "rectangular",
        text: "continue_with",
        width: Math.min(360, containerRef.current.clientWidth || 360),
      });
    };
    renderGoogleButton();
    return () => window.clearTimeout(timer);
  }, [onCredential]);

  if (!GOOGLE_CLIENT_ID) {
    return <p className="google-setup-note">Google sign-in needs a Google OAuth client ID in <code>VITE_GOOGLE_CLIENT_ID</code>.</p>;
  }
  return (
    <div className={`google-button-wrap${disabled ? " disabled" : ""}`}>
      <div ref={containerRef} />
      {disabled && <div className="google-button-cover"><LoaderCircle size={16} /> Please wait…</div>}
    </div>
  );
}

function TextField({ label, name, value, onChange, type = "text", required = true, autoComplete, placeholder, ...props }) {
  return (
    <label className="form-field">
      <span>{label}{required && <i> *</i>}</span>
      <input
        name={name}
        type={type}
        value={value}
        onChange={onChange}
        required={required}
        autoComplete={autoComplete}
        placeholder={placeholder}
        {...props}
      />
    </label>
  );
}

function RoleChoice({ title, description, selected, onClick, icon: Icon }) {
  return (
    <button className={`role-choice${selected ? " selected" : ""}`} onClick={onClick} type="button" aria-pressed={selected}>
      <span className="role-choice-icon"><Icon size={21} /></span>
      <span className="role-choice-copy"><strong>{title}</strong><small>{description}</small></span>
      <span className="role-choice-check"><CheckCircle2 size={18} /></span>
    </button>
  );
}

export default function AuthPage({ initialMode }) {
  const [searchParams] = useSearchParams();
  const navigate = useNavigate();
  const queryRole = searchParams.get("role");
  const normalizedQueryRole = queryRole === "DRIVER" ? "DELIVERY_PARTNER" : queryRole;
  const validQueryRole = ["FARMER", "CONSUMER", "DELIVERY_PARTNER"].includes(normalizedQueryRole) ? normalizedQueryRole : "";
  const [mode, setMode] = useState(initialMode === "register" && !validQueryRole ? "choose" : initialMode);
  const [role, setRole] = useState(validQueryRole);
  const [form, setForm] = useState(emptyForm);
  const [credentials, setCredentials] = useState({ email: "", password: "" });
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);

  useEffect(() => {
    setForm(emptyForm);
    setCredentials({ email: "", password: "" });
    setError("");
    if (initialMode === "register" && validQueryRole) {
      setRole(validQueryRole);
      setMode("register");
    } else if (initialMode === "register" || initialMode === "choose") {
      setRole("");
      setMode("choose");
    } else {
      setRole("");
      setMode("login");
    }
  }, [initialMode, validQueryRole]);

  const finishAuthentication = useCallback((response, email = "") => {
    if (response.emailVerified === false) {
      saveSession({ ...response, token: null, refreshToken: null });
      navigate(`/verify-email?email=${encodeURIComponent(email)}`, { replace: true });
      return;
    }
    if (["FARMER", "DELIVERY_PARTNER"].includes(response.role) && response.status === "PENDING_APPROVAL") {
      saveSession({ ...response, token: null, refreshToken: null });
      navigate(response.role === "FARMER" ? "/farmer/pending" : "/delivery-partner/pending", { replace: true });
      return;
    }
    if (!response.token || !response.refreshToken) {
      setError("Sign-in did not return a session. Please try again.");
      return;
    }
    saveSession(response);
    const dashboard = {
      ADMIN: "/admin/dashboard",
      FARMER: "/farmer/dashboard",
      CONSUMER: "/consumer/dashboard",
      DELIVERY_PARTNER: "/delivery/dashboard",
    }[response.role];
    if (!dashboard) {
      setError("Your account has an unsupported role. Contact FarmConnect support.");
      return;
    }
    navigate(dashboard, { replace: true });
  }, [navigate]);

  const submitLogin = async (event) => {
    event.preventDefault();
    setError("");
    setBusy(true);
    try {
      const { data } = await authApi.login(credentials);
      finishAuthentication(data, credentials.email);
    } catch (requestError) {
      setError(requestError.response?.data?.message || "We couldn’t sign you in. Check your details and try again.");
    } finally {
      setBusy(false);
    }
  };

  const submitRegistration = async (event) => {
    event.preventDefault();
    setError("");
    if (form.password !== form.confirmPassword) {
      setError("Those passwords don’t match yet.");
      return;
    }
    setBusy(true);
    const farmer = role === "FARMER"
      ? {
          farmName: form.farmName,
          farmAddress: form.farmAddress,
          village: form.village,
          district: form.district,
          state: form.state,
          pincode: form.pincode,
          farmSize: Number(form.farmSize),
          primaryCrops: form.primaryCrops,
          aadhaarNumber: form.aadhaarNumber,
          farmLicense: form.farmLicense || null,
        }
      : undefined;
    try {
      const { data } = await authApi.register({
        name: form.name,
        email: form.email,
        phone: form.phone,
        password: form.password,
        role,
        consumer: null,
        farmer,
      });
      finishAuthentication(data, form.email);
    } catch (requestError) {
      setError(requestError.response?.data?.message || "We couldn’t create your account. Please check the form and try again.");
    } finally {
      setBusy(false);
    }
  };

  const onGoogleCredential = useCallback(async (credential) => {
    setError("");
    setBusy(true);
    const request = { credential };
    if (mode === "register") {
      request.role = role;
      if (role === "FARMER") {
        request.phone = form.phone;
        request.farmer = {
          farmName: form.farmName,
          farmAddress: form.farmAddress,
          village: form.village,
          district: form.district,
          state: form.state,
          pincode: form.pincode,
          farmSize: Number(form.farmSize),
          primaryCrops: form.primaryCrops,
          aadhaarNumber: form.aadhaarNumber,
          farmLicense: form.farmLicense || null,
        };
      }
      if (role === "DELIVERY_PARTNER") request.phone = form.phone;
    }
    try {
      const { data } = await authApi.googleLogin(request);
      finishAuthentication(data);
    } catch (requestError) {
      setError(requestError.response?.data?.message || "Google sign-in couldn’t be completed. Please try again.");
    } finally {
      setBusy(false);
    }
  }, [finishAuthentication, form, mode, role]);

  const changeForm = (event) => {
    const { name, value } = event.target;
    setForm((current) => ({ ...current, [name]: value }));
  };
  const changeCredentials = (event) => {
    const { name, value } = event.target;
    setCredentials((current) => ({ ...current, [name]: value }));
  };
  const chooseRole = (selectedRole) => {
    setRole(selectedRole);
    setMode("register");
    setError("");
  };

  return (
    <main className="auth-page auth-page-wide">
      <Link to="/" className="auth-back"><ArrowLeft size={16} /> Back to the marketplace</Link>
      <section className={`auth-card auth-card-wide ${mode === "register" ? "register-card" : ""}`}>
        <Logo />
        {mode === "choose" && (
          <div className="auth-step">
            <div className="auth-illustration"><Sprout size={27} /><span>GOOD FOOD, GOOD PEOPLE</span></div>
            <p className="eyebrow">A PLACE AT THE TABLE</p>
            <h1>How will you <em>join us?</em></h1>
            <p className="auth-description">Shop local, share your harvest, or deliver fresh food to nearby homes.</p>
            <div className="role-choices">
              <RoleChoice title="Farmer" description="Share your harvest with local homes." icon={Tractor} onClick={() => chooseRole("FARMER")} />
              <RoleChoice title="User" description="Find fresh food from nearby farms." icon={ShoppingBag} onClick={() => chooseRole("CONSUMER")} />
              <RoleChoice title="Driver" description="Pick up and deliver local orders." icon={Truck} onClick={() => chooseRole("DELIVERY_PARTNER")} />
            </div>
            <p className="auth-switch">Already have an account? <Link to="/login">Sign in</Link></p>
          </div>
        )}

        {mode === "login" && (
          <div className="auth-step">
            <p className="eyebrow">WELCOME BACK</p>
            <h1>Come on <em>in.</em></h1>
            <p className="auth-description">Sign in to pick up where you left off.</p>
            <GoogleSignIn onCredential={onGoogleCredential} disabled={busy} />
            <div className="auth-divider"><span />OR CONTINUE WITH EMAIL<span /></div>
            <form className="auth-form" onSubmit={submitLogin}>
              <TextField label="Email" name="email" type="email" value={credentials.email} onChange={changeCredentials} autoComplete="email" placeholder="you@example.com" />
              <TextField label="Password" name="password" type="password" value={credentials.password} onChange={changeCredentials} autoComplete="current-password" />
              {error && <ErrorMessage>{error}</ErrorMessage>}
              <button className="button button-dark auth-submit" type="submit" disabled={busy}>
                {busy ? "Signing you in…" : "Login"} <ArrowRight size={16} />
              </button>
            </form>
            <div className="auth-join-links">
              <Link to="/forgot-password">Forgot your password?</Link>
              <Link to="/verify-email">Resend verification email</Link>
            </div>
            <div className="auth-join-links">
              <span>New user?</span>
              <Link to="/signup?role=CONSUMER">Join as Consumer</Link>
              <Link to="/signup?role=FARMER">Join as Farmer</Link>
              <Link to="/signup?role=DRIVER">Join as Driver</Link>
            </div>
          </div>
        )}

        {mode === "register" && (
          <div className="auth-step">
            <button type="button" className="auth-step-back" onClick={() => { setMode("choose"); setError(""); }}>
              <ArrowLeft size={14} /> Change role
            </button>
            <p className="eyebrow">{role === "FARMER" ? "GROW WITH US" : role === "DELIVERY_PARTNER" ? "DELIVER GOOD THINGS" : "WELCOME TO THE TABLE"}</p>
            <h1>Join as a <em>{role === "FARMER" ? "farmer." : role === "DELIVERY_PARTNER" ? "driver." : "consumer."}</em></h1>
            {role === "FARMER" && <p className="auth-description">Farmer accounts are activated after our team reviews your farm application.</p>}
            {role === "DELIVERY_PARTNER" && <p className="auth-description">Driver accounts are activated after our team reviews your application.</p>}
            <GoogleSignIn onCredential={onGoogleCredential} disabled={busy} />
            <div className="auth-divider"><span />OR SIGN UP WITH EMAIL<span /></div>
            <form className="auth-form" onSubmit={submitRegistration}>
              <div className="form-grid">
                {(role === "FARMER" || role === "DELIVERY_PARTNER") && (
                  <>
                    <TextField label="Full name" name="name" value={form.name} onChange={changeForm} autoComplete="name" />
                    <TextField label="Phone number" name="phone" type="tel" value={form.phone} onChange={changeForm} autoComplete="tel" />
                  </>
                )}
                <TextField label="Email" name="email" type="email" value={form.email} onChange={changeForm} autoComplete="email" placeholder="you@example.com" />
                {role === "FARMER" && (
                  <>
                    <TextField label="Farm name" name="farmName" value={form.farmName} onChange={changeForm} />
                    <TextField label="Farm address" name="farmAddress" value={form.farmAddress} onChange={changeForm} />
                    <TextField label="Village" name="village" value={form.village} onChange={changeForm} />
                    <TextField label="District" name="district" value={form.district} onChange={changeForm} />
                    <TextField label="State" name="state" value={form.state} onChange={changeForm} />
                    <TextField label="Pincode" name="pincode" value={form.pincode} onChange={changeForm} autoComplete="postal-code" />
                    <TextField label="Farm size (acres)" name="farmSize" type="number" min="0.01" step="0.01" value={form.farmSize} onChange={changeForm} />
                    <TextField label="Primary crops" name="primaryCrops" value={form.primaryCrops} onChange={changeForm} placeholder="e.g. tomatoes, rice" />
                    <TextField label="Aadhaar number" name="aadhaarNumber" value={form.aadhaarNumber} onChange={changeForm} autoComplete="off" inputMode="numeric" minLength="12" maxLength="32" />
                    <TextField label="Farm license (optional)" name="farmLicense" value={form.farmLicense} onChange={changeForm} required={false} />
                  </>
                )}
                <TextField label="Password" name="password" type="password" value={form.password} onChange={changeForm} autoComplete="new-password" minLength="10" maxLength="72" />
                <TextField label="Confirm password" name="confirmPassword" type="password" value={form.confirmPassword} onChange={changeForm} autoComplete="new-password" minLength="10" maxLength="72" />
              </div>
              {error && <ErrorMessage>{error}</ErrorMessage>}
              <button className="button button-dark auth-submit" type="submit" disabled={busy}>
                {busy ? "Creating your account…" : role === "FARMER" ? "Submit farm application" : role === "DELIVERY_PARTNER" ? "Submit driver application" : "Create account"} <ArrowRight size={16} />
              </button>
            </form>
            <div className="auth-join-links"><span>Already a member?</span><Link to="/login">Sign in</Link></div>
          </div>
        )}
      </section>
      <p className="auth-footnote">Connecting farms directly to consumers.</p>
    </main>
  );
}

function ErrorMessage({ children }) {
  return <p className="auth-error" role="alert"><CircleAlert size={15} />{children}</p>;
}
