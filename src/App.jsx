import { Navigate, Route, Routes } from "react-router-dom";
import Home from "./pages/Home.jsx";
import FarmPage from "./pages/FarmPage.jsx";
import AuthPage from "./pages/AuthPage.jsx";
import PasswordResetPage from "./pages/PasswordResetPage.jsx";
import EmailVerificationPage from "./pages/EmailVerificationPage.jsx";
import Dashboard from "./pages/Dashboard.jsx";

export default function App() {
  return (
    <Routes>
      <Route path="/" element={<Home />} />
      <Route path="/farms/:farmId" element={<FarmPage />} />
      <Route path="/auth" element={<AuthPage initialMode="choose" />} />
      <Route path="/signup" element={<AuthPage initialMode="register" />} />
      <Route path="/login" element={<AuthPage initialMode="login" />} />
      <Route path="/forgot-password" element={<PasswordResetPage mode="forgot" />} />
      <Route path="/reset-password" element={<PasswordResetPage mode="reset" />} />
      <Route path="/verify-email" element={<EmailVerificationPage />} />
      <Route path="/consumer/dashboard" element={<Dashboard requiredRole="CONSUMER" />} />
      <Route path="/consumer/orders" element={<Dashboard requiredRole="CONSUMER" ordersOnly />} />
      <Route path="/farmer/dashboard" element={<Dashboard requiredRole="FARMER" />} />
      <Route path="/admin/dashboard" element={<Dashboard requiredRole="ADMIN" />} />
      <Route path="/delivery/dashboard" element={<Dashboard requiredRole="DELIVERY_PARTNER" />} />
      <Route path="/farmer/pending" element={<Dashboard pending pendingRole="FARMER" />} />
      <Route path="/delivery-partner/pending" element={<Dashboard pending pendingRole="DELIVERY_PARTNER" />} />
      <Route path="/dashboard" element={<Navigate to="/auth" replace />} />
      <Route path="*" element={<Navigate to="/" replace />} />
    </Routes>
  );
}
