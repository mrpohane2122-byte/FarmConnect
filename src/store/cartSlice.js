import { createSlice } from "@reduxjs/toolkit";

const cartSlice = createSlice({
  name: "cart",
  initialState: { items: [] },
  reducers: {
    addToCart(state, action) {
      const product = action.payload;
      const existing = state.items.find((item) => item.id === product.id);
      const stockQuantity = Number(product.stockQuantity);
      if (existing) {
        if (Number.isFinite(stockQuantity) && existing.quantity >= stockQuantity) return;
        existing.quantity += 1;
      }
      else state.items.push({ ...product, quantity: 1 });
    },
    removeFromCart(state, action) {
      state.items = state.items.filter((item) => item.id !== action.payload);
    },
    updateQuantity(state, action) {
      const { id, quantity } = action.payload;
      const item = state.items.find((entry) => entry.id === id);
      if (item) {
        if (quantity < 1) state.items = state.items.filter((entry) => entry.id !== id);
        else {
          const stockQuantity = Number(item.stockQuantity);
          item.quantity = Number.isFinite(stockQuantity)
            ? Math.min(quantity, stockQuantity)
            : quantity;
        }
      }
    },
    clearCart(state) {
      state.items = [];
    },
  },
});

export const { addToCart, removeFromCart, updateQuantity, clearCart } = cartSlice.actions;
export default cartSlice.reducer;
