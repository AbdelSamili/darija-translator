# Darija Translator

Web service REST Java (Jakarta REST + Jakarta Security, Open Liberty) qui traduit un texte
en darija marocaine grâce à Google Gemini, avec plusieurs clients.

| Dossier | Contenu |
|---|---|
| `backend/` | Service REST (Maven, Open Liberty) |
| `chrome-extension/` | Extension Chrome Manifest V3 |
| `clients/php/` | Client PHP |
| `clients/python/` | Client Python |
| `mobile/` | Application React Native (Expo) |
| `docs/uml/` | Diagrammes UML |

Configuration : copier `.env.example` et renseigner `GEMINI_API_KEY` (jamais committée).

## Backend (service REST)

Jakarta EE 10 (Jakarta REST 3.1, CDI 4.0, JSON-B 3.0) sur Open Liberty, packaging `war`.
L'authentification Basic sera ajoutée à l'étape suivante : pour l'instant l'API est ouverte.

### Architecture

```
TranslatorResource (POST /api/translate)    HealthResource (GET /api/health)
        │
TranslationService   validation (texte vide, > 2000 caractères, code langue), prompt, mesure de durée
        │
LlmClient (interface) ◄── GeminiClient       java.net.http.HttpClient → API Gemini generateContent
```

`TranslatorExceptionMapper` convertit toutes les exceptions en réponse JSON.

### Prérequis

- JDK 21 ou plus récent (testé avec JDK 25), Maven 3.9+
- Une clé API Gemini gratuite : https://aistudio.google.com/apikey

### Variables d'environnement

| Variable | Rôle | Par défaut |
|---|---|---|
| `GEMINI_API_KEY` | clé API Gemini (obligatoire pour traduire) | aucune → 503 |
| `GEMINI_MODEL` | modèle Gemini | `gemini-3.8-flash` (dans `translator.properties`) |
| `GEMINI_TIMEOUT_SECONDS` | délai max d'un appel à Gemini | `30` |

Le modèle par défaut est `gemini-3.8-flash` : c'est le Flash stable disponible dans l'offre gratuite
(documentation Google consultée le 01/12/2026). `gemini-2.5-flash` est déprécié. Si le modèle
gratuit change, il suffit de définir `GEMINI_MODEL`, sans toucher au code.

### Démarrer (cmd)

```bat
set GEMINI_API_KEY=votre-cle
cd backend
mvn liberty:dev
```

Le serveur écoute sur `http://localhost:9080`. En mode dev, les modifications du code sont
rechargées automatiquement. Tapez `q` puis Entrée pour arrêter.

Tests unitaires (aucun appel réseau, le LLM est remplacé par un faux client) :

```bat
cd backend
mvn test
```

### API

`POST /api/translate`

```json
{ "text": "Where is the train station?", "sourceLanguage": "en" }
```

`sourceLanguage` est facultatif : s'il est absent, le modèle détecte la langue. Réponse :

```json
{ "translation": "فين كاينة محطة التران؟", "model": "gemini-3.8-flash", "durationMs": 9024 }
```

`GET /api/health` (sans authentification) :

```json
{ "status": "UP", "model": "gemini-3.8-flash", "llmConfigured": true }
```

### Erreurs

Toutes les erreurs ont la forme `{"status": 400, "error": "INVALID_INPUT", "message": "..."}`.

| HTTP | `error` | Cause |
|---|---|---|
| 400 | `INVALID_INPUT` | texte vide, texte de plus de 2 000 caractères, `sourceLanguage` mal formé |
| 400 | `INVALID_JSON` | corps JSON illisible |
| 429 | `LLM_QUOTA_EXCEEDED` | quota gratuit Gemini dépassé |
| 502 | `LLM_ERROR` | erreur de Gemini (surcharge, délai dépassé, réponse vide ou bloquée) |
| 503 | `LLM_NOT_CONFIGURED` | `GEMINI_API_KEY` non définie |

Quand Gemini renvoie une erreur temporaire (500 ou 503), le service réessaie automatiquement
jusqu'à 2 fois avant de renvoyer 502.

### Tester avec curl (cmd)

Pour afficher correctement l'arabe dans la console : `chcp 65001`.

```bat
curl http://localhost:9080/api/health

curl -X POST http://localhost:9080/api/translate -H "Content-Type: application/json" -d "{\"text\":\"Hello, how are you today?\",\"sourceLanguage\":\"en\"}"

curl -X POST http://localhost:9080/api/translate -H "Content-Type: application/json" -d "{\"text\":\"Where is the train station?\"}"

curl -i -X POST http://localhost:9080/api/translate -H "Content-Type: application/json" -d "{\"text\":\"   \"}"
```
