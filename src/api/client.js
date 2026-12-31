import axios from "axios";

export const apiClient = axios.create({
  baseURL: import.meta.env.VITE_API_URL || "/api",
  headers: { "Content-Type": "application/json" },
  timeout: 10000,
});

export const saveSession = ({ token, refreshToken, role, status, name }) => {
  if (token) localStorage.setItem("farmconnect-token", token);
  else localStorage.removeItem("farmconnect-token");
  if (refreshToken) localStorage.setItem("farmconnect-refresh-token", refreshToken);
  else localStorage.removeItem("farmconnect-refresh-token");
  if (role) localStorage.setItem("farmconnect-role", role);
  if (status) localStorage.setItem("farmconnect-status", status);
  if (name) localStorage.setItem("farmconnect-name", name);
};

export const clearSession = () => {
  localStorage.removeItem("farmconnect-token");
  localStorage.removeItem("farmconnect-refresh-token");
  localStorage.removeItem("farmconnect-role");
  localStorage.removeItem("farmconnect-status");
  localStorage.removeItem("farmconnect-name");
};

apiClient.interceptors.request.use((config) => {
  const token = localStorage.getItem("farmconnect-token");
  if (token) config.headers.Authorization = `Bearer ${token}`;
  return config;
});

apiClient.interceptors.response.use(undefined, async (error) => {
  const request = error.config;
  const refreshToken = localStorage.getItem("farmconnect-refresh-token");
  const isAuthRequest = /\/auth\/(login|register|google|refresh)$/.test(request?.url || "");
  if (error.response?.status !== 401 || !request || request._retry || isAuthRequest || !refreshToken) {
    return Promise.reject(error);
  }
  request._retry = true;
  try {
    const { data } = await axios.post(
      `${apiClient.defaults.baseURL}/auth/refresh`,
      { refreshToken },
      { timeout: 10000 },
    );
    saveSession(data);
    request.headers.Authorization = `Bearer ${data.token}`;
    return apiClient(request);
  } catch (refreshError) {
    clearSession();
    return Promise.reject(refreshError);
  }
});

export const authApi = {
  register: (details) => apiClient.post("/auth/register", details),
  login: (credentials) => apiClient.post("/auth/login", credentials),
  googleLogin: (credential) => apiClient.post("/auth/google", credential),
  logout: () => {
    const refreshToken = localStorage.getItem("farmconnect-refresh-token");
    return refreshToken
      ? apiClient.post("/auth/logout", { refreshToken })
      : Promise.resolve();
  },
  forgotPassword: (email) => apiClient.post("/auth/forgot-password", { email }),
  resetPassword: (token, password) => apiClient.post("/auth/reset-password", { token, password }),
  requestEmailVerification: (email) => apiClient.post("/auth/email-verification/request", { email }),
  verifyEmail: (token) => apiClient.post("/auth/email-verification/verify", { token }),
  pendingFarmers: () => apiClient.get("/admin/farmers/pending"),
  approveFarmer: (id) => apiClient.patch(`/admin/farmers/${id}/approve`),
  pendingDeliveryPartners: () => apiClient.get("/admin/delivery-partners/pending"),
  approveDeliveryPartner: (id) => apiClient.patch(`/admin/delivery-partners/${id}/approve`),
};

export const productsApi = {
  search: (params) => apiClient.get("/products", { params }),
  farmerList: () => apiClient.get("/farmer/products"),
  create: (product) => apiClient.post("/farmer/products", product),
  update: (id, product) => apiClient.put(`/farmer/products/${id}`, product),
  remove: (id) => apiClient.delete(`/farmer/products/${id}`),
  uploadImage: (id, file, onUploadProgress) => {
    const data = new FormData();
    data.append("file", file);
    return apiClient.post(`/farmer/products/${id}/images`, data, {
      headers: { "Content-Type": "multipart/form-data" },
      onUploadProgress,
    });
  },
  deleteImage: (id, imageId) => apiClient.delete(
    imageId ? `/farmer/products/${id}/images/${imageId}` : `/farmer/products/${id}/images`,
  ),
};

export const farmsApi = {
  discover: (params, signal) => apiClient.get("/farms/discover", { params, signal }),
  categories: (params, signal) => apiClient.get("/farms/categories", { params, signal }),
  details: (id, params, signal) => apiClient.get(`/farms/${encodeURIComponent(id)}`, { params, signal }),
  products: (id, params, signal) => apiClient.get(`/farms/${encodeURIComponent(id)}/products`, { params, signal }),
  deliveryCheck: (farmIds, latitude, longitude, signal) => apiClient.get("/farms/delivery-check", {
    params: { farmIds, latitude, longitude },
    signal,
  }),
};

export const farmerProfileApi = {
  get: () => apiClient.get("/farmer/profile"),
  update: (profile) => apiClient.put("/farmer/profile", profile),
  uploadCover: (file, onUploadProgress) => {
    const data = new FormData();
    data.append("file", file);
    return apiClient.post("/farmer/profile/cover", data, {
      headers: { "Content-Type": "multipart/form-data" },
      onUploadProgress,
    });
  },
  deleteCover: () => apiClient.delete("/farmer/profile/cover"),
  uploadGallery: (file, onUploadProgress) => {
    const data = new FormData();
    data.append("file", file);
    return apiClient.post("/farmer/profile/gallery", data, {
      headers: { "Content-Type": "multipart/form-data" },
      onUploadProgress,
    });
  },
  deleteGallery: (imageId) => apiClient.delete(`/farmer/profile/gallery/${imageId}`),
};

export const reviewsApi = {
  forFarm: (farmId) => apiClient.get(`/reviews/farm/${farmId}`),
  submit: (review) => apiClient.post("/reviews", review),
  farmerList: () => apiClient.get("/farmer/reviews"),
};

export const ordersApi = {
  place: (order) => apiClient.post("/orders", order),
  mine: () => apiClient.get("/orders"),
  details: (id) => apiClient.get(`/orders/${id}`),
  tracking: (id) => apiClient.get(`/orders/${id}/tracking`),
  farmerOrders: () => apiClient.get("/farmer/orders"),
  updateFarmerOrder: (id, update) => apiClient.patch(`/farmer/orders/${id}`, update),
  markPaymentReceived: (id) => apiClient.patch(`/farmer/orders/${id}/payment-received`),
  farmerAnalytics: () => apiClient.get("/farmer/orders/analytics"),
  adminOrders: () => apiClient.get("/admin/orders"),
  availableDeliveryJobs: () => apiClient.get("/delivery/jobs/available"),
  deliveryPartnerJobs: () => apiClient.get("/delivery/jobs/mine"),
  claimDeliveryJob: (id) => apiClient.post(`/delivery/jobs/${id}/claim`),
  updateDeliveryJob: (id, status) => apiClient.patch(`/delivery/jobs/${id}`, { status }),
};

export const deliveryApi = {
  profile: () => apiClient.get("/delivery/profile"),
  updateProfile: (profile) => apiClient.put("/delivery/profile", profile),
  setAvailability: (online) => apiClient.put("/delivery/availability", { online }),
  offers: () => apiClient.get("/delivery/offers"),
  acceptOffer: (id) => apiClient.patch(`/delivery/offers/${id}/accept`),
  rejectOffer: (id) => apiClient.patch(`/delivery/offers/${id}/reject`),
  updateStatus: (id, update) => apiClient.patch(`/delivery/jobs/${id}/status`, update),
  earnings: () => apiClient.get("/delivery/earnings"),
};

export const adminApi = {
  controlTower: () => apiClient.get("/admin/control-tower"),
};

export const notificationsApi = {
  list: () => apiClient.get("/notifications"),
  markRead: (id) => apiClient.patch(`/notifications/${id}/read`),
  markAllRead: () => apiClient.patch("/notifications/read-all"),
  vapidKey: () => apiClient.get("/notifications/push/vapid-key"),
  savePushSubscription: (subscription) => apiClient.put("/notifications/push-subscriptions", subscription),
  removePushSubscription: (endpoint) => apiClient.delete("/notifications/push-subscriptions", { data: { endpoint } }),
};
