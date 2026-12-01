// URL par défaut du serveur : variable EXPO_PUBLIC_SERVER_URL, sinon "extra.defaultServerUrl" de app.json.
// Le téléphone ne peut pas joindre "localhost" : il faut l'adresse IP du PC sur le Wi-Fi (ipconfig).
import Constants from "expo-constants";

export const DEFAULT_SERVER_URL =
  process.env.EXPO_PUBLIC_SERVER_URL ||
  Constants.expoConfig?.extra?.defaultServerUrl ||
  "http://192.168.1.10:9080";
