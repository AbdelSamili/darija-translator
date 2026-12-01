// Réglages de l'application, stockés chiffrés avec expo-secure-store (Keystore Android / Keychain iOS).
import * as SecureStore from "expo-secure-store";
import { DEFAULT_SERVER_URL } from "./config";

const KEYS = { serverUrl: "serverUrl", username: "username", password: "password" };

export async function loadSettings() {
  const [serverUrl, username, password] = await Promise.all([
    SecureStore.getItemAsync(KEYS.serverUrl),
    SecureStore.getItemAsync(KEYS.username),
    SecureStore.getItemAsync(KEYS.password),
  ]);
  return {
    serverUrl: serverUrl || DEFAULT_SERVER_URL,
    username: username || "",
    password: password || "",
  };
}

export async function saveSettings({ serverUrl, username, password }) {
  await Promise.all([
    SecureStore.setItemAsync(KEYS.serverUrl, serverUrl),
    SecureStore.setItemAsync(KEYS.username, username),
    SecureStore.setItemAsync(KEYS.password, password),
  ]);
}
