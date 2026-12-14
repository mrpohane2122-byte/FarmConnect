import { configureStore } from "@reduxjs/toolkit";
import cartReducer from "./cartSlice.js";

const loadCart = () => {
  try {
    const savedCart = localStorage.getItem("farmconnect-cart");
    return savedCart ? JSON.parse(savedCart) : undefined;
  } catch {
    return undefined;
  }
};

export const store = configureStore({
  reducer: { cart: cartReducer },
  preloadedState: { cart: loadCart() },
});

store.subscribe(() => {
  try {
    localStorage.setItem("farmconnect-cart", JSON.stringify(store.getState().cart));
  } catch {
    // The cart remains usable for this session when browser storage is unavailable.
  }
});
