import assert from "node:assert/strict";
import test from "node:test";
import reducer, { addToCart, clearCart, updateQuantity } from "./cartSlice.js";

const product = {
  id: "product-1",
  name: "Fresh Tomatoes",
  price: 25,
  unit: "kg",
  stockQuantity: 2,
};

test("cart never exceeds the available product stock", () => {
  let state = reducer(undefined, addToCart(product));
  state = reducer(state, addToCart(product));
  state = reducer(state, addToCart(product));
  state = reducer(state, updateQuantity({ id: product.id, quantity: 99 }));

  assert.equal(state.items[0].quantity, 2);
});

test("clearing a completed order cart allows a new order", () => {
  let state = reducer(undefined, addToCart(product));
  state = reducer(state, clearCart());
  state = reducer(state, addToCart(product));

  assert.equal(state.items.length, 1);
  assert.equal(state.items[0].quantity, 1);
});
