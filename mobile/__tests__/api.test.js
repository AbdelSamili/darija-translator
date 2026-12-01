// Tests du client HTTP : fetch est simulé, aucun appel réseau (ni Gemini, ni serveur).
import { ApiError, basicAuth, checkConnection, translate, MAX_LENGTH } from "../src/api";
import { normalizeServerUrl } from "../src/url";

const settings = { serverUrl: "http://192.168.1.10:9080", username: "alice", password: "secret" };

function jsonResponse(status, body) {
  return { ok: status >= 200 && status < 300, status, json: async () => body };
}

beforeEach(() => {
  global.fetch = jest.fn();
});

describe("basicAuth", () => {
  test("encode utilisateur:mot de passe", () => {
    expect(basicAuth("alice", "secret")).toBe("Basic " + Buffer.from("alice:secret").toString("base64"));
  });

  test("encode les caractères non ASCII en UTF-8", () => {
    expect(basicAuth("élève", "مرحبا")).toBe("Basic " + Buffer.from("élève:مرحبا", "utf8").toString("base64"));
  });
});

describe("translate", () => {
  test("envoie POST /api/translate avec Basic et JSON", async () => {
    fetch.mockResolvedValue(jsonResponse(200, { translation: "سلام", model: "mock", durationMs: 1, cached: false }));
    const result = await translate("  Hello  ", settings);

    expect(result.translation).toBe("سلام");
    const [url, options] = fetch.mock.calls[0];
    expect(url).toBe("http://192.168.1.10:9080/api/translate");
    expect(options.method).toBe("POST");
    expect(options.headers.Authorization).toBe(basicAuth("alice", "secret"));
    expect(options.headers["Content-Type"]).toBe("application/json");
    expect(JSON.parse(options.body)).toEqual({ text: "Hello" });
  });

  test.each([
    [401, /Identifiants incorrects/, true],
    [403, /rôle « translator »/, true],
    [404, /introuvable/, true],
    [429, /Quota/, false],
    [502, /erreur/, false],
    [503, /pas configuré/, false],
    [500, /HTTP 500/, false],
  ])("HTTP %i → message clair", async (status, pattern, needsSettings) => {
    fetch.mockResolvedValue(jsonResponse(status, { status, error: "x", message: "détail" }));
    const err = await translate("Hello", settings).catch((e) => e);
    expect(err).toBeInstanceOf(ApiError);
    expect(err.status).toBe(status);
    expect(err.message).toMatch(pattern);
    expect(err.needsSettings).toBe(needsSettings);
  });

  test("400 reprend le message du serveur", async () => {
    fetch.mockResolvedValue(jsonResponse(400, { error: "invalid_input", message: "Texte vide" }));
    await expect(translate("Hello", settings)).rejects.toThrow("Requête refusée : Texte vide.");
  });

  test("erreur réseau → conseil Wi-Fi / IP / pare-feu", async () => {
    fetch.mockRejectedValue(new TypeError("Network request failed"));
    const err = await translate("Hello", settings).catch((e) => e);
    expect(err.message).toMatch(/même Wi-Fi/);
    expect(err.needsSettings).toBe(true);
  });

  test("délai dépassé → message de timeout", async () => {
    fetch.mockImplementation(
      (_url, { signal }) =>
        new Promise((_resolve, reject) => {
          signal.addEventListener("abort", () => {
            const e = new Error("aborted");
            e.name = "AbortError";
            reject(e);
          });
        })
    );
    await expect(translate("Hello", settings, { timeoutMs: 10 })).rejects.toThrow(/trop de temps/);
  });

  test("identifiants manquants → pas d'appel réseau", async () => {
    const err = await translate("Hello", { ...settings, password: "" }).catch((e) => e);
    expect(err.needsSettings).toBe(true);
    expect(fetch).not.toHaveBeenCalled();
  });

  test("texte vide ou trop long → pas d'appel réseau", async () => {
    await expect(translate("   ", settings)).rejects.toThrow(/Saisissez/);
    await expect(translate("a".repeat(MAX_LENGTH + 1), settings)).rejects.toThrow(/trop long/);
    expect(fetch).not.toHaveBeenCalled();
  });
});

describe("checkConnection", () => {
  test("vérifie /api/health puis une traduction", async () => {
    fetch
      .mockResolvedValueOnce(jsonResponse(200, { status: "UP" }))
      .mockResolvedValueOnce(jsonResponse(200, { translation: "سلام", model: "mock", durationMs: 1, cached: true }));
    const { health, result } = await checkConnection(settings);
    expect(health.status).toBe("UP");
    expect(result.translation).toBe("سلام");
    expect(fetch.mock.calls[0][0]).toBe("http://192.168.1.10:9080/api/health");
  });
});

describe("normalizeServerUrl", () => {
  test("retire le slash final et accepte une IP", () => {
    expect(normalizeServerUrl(" http://192.168.1.10:9080/ ")).toBe("http://192.168.1.10:9080");
    expect(normalizeServerUrl("HTTPS://exemple.ma/api/")).toBe("https://exemple.ma/api");
  });

  test.each(["http://localhost:9080", "http://127.0.0.1:9080", "http://0.0.0.0:9080"])(
    "refuse %s (injoignable depuis le téléphone)",
    (url) => {
      expect(() => normalizeServerUrl(url)).toThrow(/localhost/);
    }
  );

  test.each(["", "192.168.1.10:9080", "ftp://exemple.ma"])("refuse l'URL invalide %p", (url) => {
    expect(() => normalizeServerUrl(url)).toThrow(/URL invalide/);
  });
});
