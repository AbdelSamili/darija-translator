// Validation de l'URL du serveur (sans dépendance native : testable avec Jest).

const LOOPBACK_HOSTS = ["localhost", "127.0.0.1", "[::1]", "0.0.0.0"];

/**
 * Valide et normalise une URL de serveur : http(s) uniquement, sans slash final.
 * Refuse localhost : sur le téléphone, "localhost" désigne le téléphone lui-même, pas le PC.
 * Lève une Error avec un message en français si l'URL est invalide.
 */
export function normalizeServerUrl(raw) {
  const value = (raw || "").trim();
  const match = /^(https?):\/\/([^/?#\s]+)(\/[^?#\s]*)?$/i.exec(value);
  if (!match) {
    throw new Error("URL invalide. Exemple : http://192.168.1.10:9080");
  }
  const host = match[2].replace(/:\d+$/, "").toLowerCase();
  if (LOOPBACK_HOSTS.includes(host)) {
    throw new Error(
      "« localhost » désigne le téléphone lui-même. Utilisez l'adresse IP du PC sur le Wi-Fi " +
        "(commande ipconfig, ligne « Adresse IPv4 » de la carte Wi-Fi), ex. http://192.168.1.10:9080"
    );
  }
  return `${match[1].toLowerCase()}://${match[2]}${match[3] || ""}`.replace(/\/+$/, "");
}
