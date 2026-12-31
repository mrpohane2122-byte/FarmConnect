import { act, cleanup, fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import { configureStore } from "@reduxjs/toolkit";
import { Provider } from "react-redux";
import { MemoryRouter } from "react-router-dom";
import { afterEach, beforeEach, expect, test, vi } from "vitest";
import App from "../App.jsx";
import { farmsApi, ordersApi } from "../api/client.js";
import cartReducer from "../store/cartSlice.js";
import { getSavedLocation, saveLocation, toCoordinates } from "../utils/location.js";

vi.mock("../components/CoordinatePicker.jsx", () => ({
  default: ({ latitude, longitude, onChange }) => (
    <button type="button" onClick={() => onChange(28.61, 77.2)}>pin {String(latitude)},{String(longitude)}</button>
  ),
}));

const PUNE = { label: "Kothrud, Pune", fullAddress: "Kothrud, Pune, Maharashtra", lat: 18.5, lng: 73.8 };
const greenValley = {
  id: "farm-1", name: "Green Valley", description: "Family farm", location: "Mulshi, Pune", imageUrl: null,
  categories: ["vegetables"], productCount: 2, distanceKm: 12.3, deliveryStatus: "DELIVERABLE", matchedProducts: [],
};
const tomato = {
  id: "p1", farmId: "farm-1", farmName: "Green Valley", location: "Mulshi, Pune", name: "Tomatoes",
  category: "vegetables", price: 40, unit: "kg", stockQuantity: 5, imageUrl: null,
};
const onion = { ...tomato, id: "p2", name: "Onions", stockQuantity: 0 };
const farmPage = (items, totalItems = items.length) => ({ data: { items, page: 0, size: 12, totalItems } });
const httpError = (status) => Object.assign(new Error(), { response: { status, data: {} } });

let store;
const openApp = (path = "/", cart = []) => {
  store = configureStore({ reducer: { cart: cartReducer }, preloadedState: { cart: { items: cart } } });
  return render(<Provider store={store}><MemoryRouter initialEntries={[path]}><App /></MemoryRouter></Provider>);
};
const basket = [{ ...tomato, farm: "Green Valley", quantity: 2 }];

beforeEach(() => {
  localStorage.clear();
  window.scrollTo = vi.fn();
  Element.prototype.scrollIntoView = vi.fn();
  vi.spyOn(farmsApi, "discover").mockResolvedValue(farmPage([greenValley]));
  vi.spyOn(farmsApi, "categories").mockResolvedValue({ data: [{ name: "vegetables", farmCount: 1 }] });
  vi.spyOn(farmsApi, "details").mockResolvedValue({ data: greenValley });
  vi.spyOn(farmsApi, "products").mockResolvedValue({ data: { items: [tomato, onion], page: 0, size: 24, totalItems: 2 } });
  vi.spyOn(farmsApi, "deliveryCheck").mockImplementation(async (ids, latitude) => ({
    data: [{ farmId: "farm-1", deliveryStatus: latitude < 25 ? "DELIVERABLE" : "OUT_OF_RANGE" }],
  }));
});
afterEach(() => {
  cleanup();
  vi.restoreAllMocks();
});

test("homepage lists farms for the saved location and opens a farm's own catalog", async () => {
  saveLocation(PUNE);
  openApp();
  const link = await screen.findByRole("link", { name: "Green Valley" });
  expect(farmsApi.discover.mock.calls.at(-1)[0]).toMatchObject({ latitude: 18.5, longitude: 73.8 });
  expect(screen.getByText("Delivers to you")).toBeTruthy();
  expect(screen.getByText(/12\.3 km away/)).toBeTruthy();
  expect(screen.queryByText("Tomatoes")).toBeNull();

  fireEvent.click(link);
  expect(await screen.findByText("Tomatoes")).toBeTruthy();
  expect(farmsApi.products.mock.calls.at(-1)[0]).toBe("farm-1");
});

test("choosing a location saves it and refetches farms", async () => {
  vi.stubGlobal("fetch", vi.fn(async () => ({
    ok: true, json: async () => [{ lat: "18.5", lon: "73.8", display_name: "Kothrud, Pune", address: { suburb: "Kothrud", city: "Pune" } }],
  })));
  openApp();
  fireEvent.click(await screen.findByRole("button", { name: "Choose delivery location" }));
  fireEvent.change(screen.getByPlaceholderText(/Search for area/), { target: { value: "Kothrud" } });
  fireEvent.click(await screen.findByRole("button", { name: /Kothrud, Pune/ }, { timeout: 2000 }));
  await waitFor(() => expect(farmsApi.discover.mock.calls.at(-1)[0].latitude).toBe(18.5));
  expect(getSavedLocation().label).toBe("Kothrud, Pune");
  vi.unstubAllGlobals();
});

test("search is debounced into one request and shows matching produce", async () => {
  farmsApi.discover.mockImplementation(async ({ q }) => farmPage([{ ...greenValley, matchedProducts: q ? ["Tomatoes"] : [] }]));
  openApp();
  await screen.findByRole("link", { name: "Green Valley" });
  const before = farmsApi.discover.mock.calls.length;
  const input = screen.getByPlaceholderText("Farm, produce or category");
  for (const value of ["to", "toma", "tomato"]) fireEvent.change(input, { target: { value } });
  expect(await screen.findByText("Tomatoes available")).toBeTruthy();
  expect(farmsApi.discover.mock.calls.length).toBe(before + 1);
  expect(farmsApi.discover.mock.calls.at(-1)[0].q).toBe("tomato");
});

test("a slow earlier response never replaces newer results", async () => {
  let resolveSlow;
  farmsApi.discover.mockImplementation(({ category }) => category
    ? Promise.resolve(farmPage([{ ...greenValley, id: "farm-2", name: "Newer Farm" }]))
    : new Promise((resolve) => { resolveSlow = resolve; }));
  openApp();
  fireEvent.click(await screen.findByRole("button", { name: "Vegetables" }));
  await screen.findByRole("link", { name: "Newer Farm" });
  await act(async () => resolveSlow(farmPage([greenValley])));
  expect(screen.queryByRole("link", { name: "Green Valley" })).toBeNull();
});

test("category filter is sent to the API and can be cleared", async () => {
  openApp();
  const chip = await screen.findByRole("button", { name: "Vegetables" });
  fireEvent.click(chip);
  await waitFor(() => expect(farmsApi.discover.mock.calls.at(-1)[0].category).toBe("vegetables"));
  expect(chip.getAttribute("aria-pressed")).toBe("true");
  fireEvent.click(screen.getByRole("button", { name: "All farms" }));
  await waitFor(() => expect(farmsApi.discover.mock.calls.at(-1)[0].category).toBeUndefined());
});

test("more farms are appended page by page", async () => {
  farmsApi.discover.mockImplementation(async ({ page }) => farmPage(
    [{ ...greenValley, id: `farm-${page}`, name: `Farm ${page}` }], 13));
  openApp();
  fireEvent.click(await screen.findByRole("button", { name: "Show more farms" }));
  expect(await screen.findByRole("link", { name: "Farm 1" })).toBeTruthy();
  expect(screen.getByRole("link", { name: "Farm 0" })).toBeTruthy();
  expect(screen.queryByRole("button", { name: "Show more farms" })).toBeNull();
});

test("empty and failed discovery explain what to do next", async () => {
  saveLocation(PUNE);
  farmsApi.discover.mockResolvedValueOnce(farmPage([]));
  openApp();
  expect(await screen.findByText("No farms deliver here yet")).toBeTruthy();
  cleanup();
  farmsApi.discover.mockRejectedValueOnce(new Error("offline"));
  openApp();
  fireEvent.click(await screen.findByRole("button", { name: "Try again" }));
  expect(await screen.findByRole("link", { name: "Green Valley" })).toBeTruthy();
});

test("farm catalog adds to the existing basket and disables sold-out produce", async () => {
  saveLocation(PUNE);
  openApp("/farms/farm-1");
  const add = await screen.findByRole("button", { name: "Add Tomatoes to basket" });
  await waitFor(() => expect(add.disabled).toBe(false));
  expect(screen.getByRole("button", { name: "Add Onions to basket" }).disabled).toBe(true);
  fireEvent.click(add);
  fireEvent.click(add);
  expect(store.getState().cart.items).toHaveLength(1);
  expect(store.getState().cart.items[0]).toMatchObject({ id: "p1", farmId: "farm-1", price: 40, quantity: 2 });
});

test("a farm outside the delivery area can be viewed but not ordered from", async () => {
  saveLocation(PUNE);
  farmsApi.details.mockResolvedValue({ data: { ...greenValley, deliveryStatus: "OUT_OF_RANGE" } });
  openApp("/farms/farm-1");
  expect(await screen.findByText(/doesn’t deliver to Kothrud, Pune/)).toBeTruthy();
  expect((await screen.findByRole("button", { name: "Add Tomatoes to basket" })).disabled).toBe(true);
});

test("missing farms and empty catalogs have their own messages", async () => {
  farmsApi.details.mockRejectedValueOnce(httpError(404));
  openApp("/farms/unknown");
  expect(await screen.findByText("This farm isn’t available")).toBeTruthy();
  cleanup();
  farmsApi.products.mockResolvedValue({ data: { items: [], page: 0, size: 24, totalItems: 0 } });
  openApp("/farms/farm-1");
  expect(await screen.findByText("No produce listed right now")).toBeTruthy();
});

test("an undeliverable basket is kept, explained and blocked from checkout", async () => {
  saveLocation({ ...PUNE, label: "Delhi", lat: 28.6, lng: 77.2 });
  openApp("/", basket);
  fireEvent.click(await screen.findByRole("button", { name: "Review basket" }));
  const dialog = within(screen.getByRole("dialog"));
  expect(dialog.getByText("Can’t be delivered to your delivery point")).toBeTruthy();
  expect(dialog.getByRole("button", { name: /Place COD order/ }).disabled).toBe(true);
  expect(store.getState().cart.items[0].quantity).toBe(2);
});

test("checkout starts at the chosen location and rechecks when the pin moves", async () => {
  saveLocation(PUNE);
  localStorage.setItem("farmconnect-role", "CONSUMER");
  localStorage.setItem("farmconnect-token", "token");
  const place = vi.spyOn(ordersApi, "place").mockResolvedValue({ data: { id: "o1", deliveryTimeSlot: "ASAP" } });
  openApp("/", basket);
  fireEvent.click(await screen.findByRole("button", { name: /Open basket/ }));
  const pin = await screen.findByText("pin 18.5,73.8");
  const order = screen.getByRole("button", { name: /Place COD order|Checking delivery/ });
  await waitFor(() => expect(order.disabled).toBe(false));
  fireEvent.change(screen.getByLabelText("Delivery address"), { target: { value: "12 MG Road" } });
  fireEvent.click(order);
  expect(await screen.findByText(/Order placed!/)).toBeTruthy();
  expect(place.mock.calls[0][0]).toMatchObject({
    items: [{ productId: "p1", quantity: 2 }], deliveryLatitude: 18.5, deliveryLongitude: 73.8,
  });
  cleanup();

  openApp("/", basket);
  fireEvent.click(await screen.findByRole("button", { name: /Open basket/ }));
  fireEvent.click(await screen.findByText(pin.textContent));
  expect(await screen.findByText("Can’t be delivered to your delivery point")).toBeTruthy();
});

test("missing or invalid coordinates are never treated as 0,0", () => {
  expect(toCoordinates(null, 73)).toBeNull();
  expect(toCoordinates("", "")).toBeNull();
  expect(toCoordinates(91, 73)).toBeNull();
  expect(toCoordinates("18.5", 73)).toEqual({ latitude: 18.5, longitude: 73 });
  localStorage.setItem("farmfresh-location", JSON.stringify({ label: "Broken", lat: null, lng: null }));
  expect(getSavedLocation()).toBeNull();
});
