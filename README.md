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

Jakarta EE 10 (Jakarta REST 3.1, CDI 4.0, JSON-B 3.0, Jakarta Security 3.0) sur Open Liberty,
packaging `war`. `POST /api/translate` exige une authentification Basic avec le rôle `translator` ;
`GET /api/health` reste public.

### Architecture

```
TranslatorResource (POST /api/translate)    HealthResource (GET /api/health)
        │
TranslationService   validation (texte vide, > 2000 caractères, code langue), prompt, mesure de durée
        │
LlmClient (interface) ◄── GeminiClient       java.net.http.HttpClient → API Gemini generateContent
```

`TranslatorExceptionMapper` convertit toutes les exceptions en réponse JSON.

Sécurité : `SecurityConfig` (`@BasicAuthenticationMechanismDefinition`) → `TranslatorIdentityStore`
(IdentityStore personnalisée) → `UserRepository` (utilisateurs lus depuis l'environnement ou un fichier,
mots de passe hachés avec `PasswordHasher`). `CorsFilter` gère le CORS.

### Prérequis

- JDK 21 ou plus récent (testé avec JDK 25), Maven 3.9+
- Une clé API Gemini gratuite : https://aistudio.google.com/apikey

### Variables d'environnement

| Variable | Rôle | Par défaut |
|---|---|---|
| `GEMINI_API_KEY` | clé API Gemini (obligatoire pour traduire) | aucune → 503 |
| `GEMINI_MODEL` | modèle Gemini | `gemini-3.8-flash` (dans `translator.properties`) |
| `GEMINI_TIMEOUT_SECONDS` | délai max d'un appel à Gemini | `30` |
| `TRANSLATOR_USER` | utilisateur principal (rôle `translator`) | aucun |
| `TRANSLATOR_PASSWORD_HASH` | hash PBKDF2 de son mot de passe | aucun |
| `TRANSLATOR_USERS_FILE` | fichier d'utilisateurs supplémentaires (facultatif) | aucun |
| `CORS_ALLOWED_ORIGINS` | origines CORS autorisées | `chrome-extension://*,http://localhost:*,http://127.0.0.1:*` |

Le modèle par défaut est `gemini-3.8-flash` : c'est le Flash stable disponible dans l'offre gratuite
(documentation Google consultée le 01/12/2026). `gemini-2.5-flash` est déprécié. Si le modèle
gratuit change, il suffit de définir `GEMINI_MODEL`, sans toucher au code.

### Démarrer (cmd)

Générez d'abord le hash de votre mot de passe :

```bat
cd backend
mvn compile
java -cp target\classes ma.darija.translator.security.PasswordHasher monMotDePasse
```

Copiez le hash affiché (`PBKDF2WithHmacSHA512:210000:...`), puis :

```bat
set GEMINI_API_KEY=votre-cle
set TRANSLATOR_USER=alice
set TRANSLATOR_PASSWORD_HASH=PBKDF2WithHmacSHA512:210000:...
mvn liberty:dev
```

Le serveur écoute sur `http://localhost:9080`. En mode dev, les modifications du code sont
rechargées automatiquement. Tapez `q` puis Entrée pour arrêter.

Tests unitaires (aucun appel réseau, le LLM est remplacé par un faux client ; sécurité et CORS testés sans conteneur) :

```bat
cd backend
mvn test
```

Tests d'intégration de la sécurité (`SecurityIT`, contre le serveur lancé ; il faut un utilisateur avec le rôle
et un utilisateur sans rôle, voir « Utilisateurs et rôles » plus bas) :

```bat
mvn test-compile failsafe:integration-test failsafe:verify -Dit.user=alice -Dit.password=... -Dit.noRoleUser=bob -Dit.noRolePassword=...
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
| 401 | `UNAUTHORIZED` | identifiants absents ou incorrects (avec l'en-tête `WWW-Authenticate: Basic realm="darija-translator"`) |
| 403 | `FORBIDDEN` | utilisateur authentifié sans le rôle `translator` |
| 429 | `LLM_QUOTA_EXCEEDED` | quota gratuit Gemini dépassé |
| 502 | `LLM_ERROR` | erreur de Gemini (surcharge, délai dépassé, réponse vide ou bloquée) |
| 503 | `LLM_NOT_CONFIGURED` | `GEMINI_API_KEY` non définie |

Quand Gemini renvoie une erreur temporaire (500 ou 503), le service réessaie automatiquement
jusqu'à 2 fois avant de renvoyer 502.

Attention : l'offre gratuite est très limitée (le 01/12/2026, Google indiquait 20 requêtes par jour pour
`gemini-3.8-flash`, et chaque nouvelle tentative compte). Une fois le quota atteint, le service renvoie 429 avec le
délai indiqué par Google. Vous pouvez alors passer à un autre modèle Flash gratuit avec `GEMINI_MODEL`
(ex. `gemini-3.6-flash`, qui a son propre quota).

### Sécurité

#### Authentification Basic : HTTPS obligatoire en production

Avec Basic, le client envoie à **chaque requête** l'en-tête
`Authorization: Basic <base64(utilisateur:motdepasse)>`. Base64 est un **encodage, pas un chiffrement** :
n'importe qui qui intercepte la requête retrouve le mot de passe immédiatement. Par exemple,
`YWxpY2U6c2VjcmV0` se décode en `alice:secret`.

En HTTP simple, les identifiants circulent donc en clair. **En production, le service doit être servi en
HTTPS uniquement** :

1. dans `server.xml`, ajouter la feature `transportSecurity-1.0` et un `<keyStore>` (certificat). Liberty écoute
   alors sur le port 9443 ;
2. dans `web.xml`, décommenter `<transport-guarantee>CONFIDENTIAL</transport-guarantee>` : le serveur refuse ou
   redirige alors les appels HTTP non chiffrés ;
3. les clients appellent `https://hote:9443/api/translate`.

En développement local (`localhost`), HTTP est acceptable.

#### Utilisateurs et rôles

- Les mots de passe ne sont **jamais stockés en clair** : seulement un hash PBKDF2-HMAC-SHA512
  (210 000 itérations, sel aléatoire), vérifié en temps constant. Un utilisateur inconnu prend autant de temps
  qu'un mauvais mot de passe : le temps de réponse ne révèle pas quels noms existent.
- Utilisateur principal : `TRANSLATOR_USER` + `TRANSLATOR_PASSWORD_HASH` (rôle `translator`).
- Utilisateurs supplémentaires (facultatif) : `TRANSLATOR_USERS_FILE` pointe vers un fichier properties
  (modèle : `backend/config/users.properties.example` ; le vrai `users.properties` est ignoré par git) :

  ```properties
  alice.password=PBKDF2WithHmacSHA512:210000:...
  alice.roles=translator
  bob.password=PBKDF2WithHmacSHA512:210000:...
  bob.roles=
  ```

  `bob` est authentifié mais n'a pas le rôle : il reçoit 403 sur `/api/translate`.
- `/api/translate` est protégé par `@RolesAllowed("translator")` et par une contrainte de sécurité dans `web.xml`.
  Sans identifiants valides, la réponse est 401 avec `WWW-Authenticate` ; sans le rôle, 403.

#### CORS

`CorsFilter` autorise les origines de `CORS_ALLOWED_ORIGINS` (par défaut l'extension Chrome
`chrome-extension://*` et les clients web locaux `http://localhost:*` et `http://127.0.0.1:*`, dont Expo web).
L'application mobile native n'envoie pas d'en-tête `Origin` et n'est pas concernée par le CORS.
Les requêtes OPTIONS de pré-vérification répondent 204 avec `Access-Control-Allow-Headers: Authorization, Content-Type`,
sans authentification. Les réponses 401/403 portent aussi les en-têtes CORS, pour que le navigateur puisse les lire.

### Collection Postman

`docs/postman/darija-translator.postman_collection.json` : importez-la dans Postman, puis renseignez les variables
de la collection (`baseUrl`, `username`, `password`, `noRoleUser`, `noRolePassword`). Chaque requête vérifie le code
attendu (200, 401, 403, 400, 204).

### Tester avec curl (cmd)

Pour afficher correctement l'arabe dans la console : `chcp 65001`.

```bat
curl http://localhost:9080/api/health

rem Bons identifiants -> 200
curl -u alice:monMotDePasse -X POST http://localhost:9080/api/translate -H "Content-Type: application/json" -d "{\"text\":\"Hello, how are you today?\",\"sourceLanguage\":\"en\"}"

rem Détection automatique de la langue
curl -u alice:monMotDePasse -X POST http://localhost:9080/api/translate -H "Content-Type: application/json" -d "{\"text\":\"Where is the train station?\"}"

rem Sans identifiants -> 401 + WWW-Authenticate
curl -i -X POST http://localhost:9080/api/translate -H "Content-Type: application/json" -d "{\"text\":\"Hello\"}"

rem Mauvais mot de passe -> 401
curl -i -u alice:faux -X POST http://localhost:9080/api/translate -H "Content-Type: application/json" -d "{\"text\":\"Hello\"}"

rem Utilisateur sans le rôle translator -> 403
curl -i -u bob:motDePasseDeBob -X POST http://localhost:9080/api/translate -H "Content-Type: application/json" -d "{\"text\":\"Hello\"}"

rem Texte vide -> 400
curl -i -u alice:monMotDePasse -X POST http://localhost:9080/api/translate -H "Content-Type: application/json" -d "{\"text\":\"   \"}"

rem Pré-vérification CORS de l'extension Chrome -> 204
curl -i -X OPTIONS http://localhost:9080/api/translate -H "Origin: chrome-extension://abcdefghijklmnop" -H "Access-Control-Request-Method: POST" -H "Access-Control-Request-Headers: authorization,content-type"
```

`-u utilisateur:motdepasse` fait construire l'en-tête `Authorization: Basic ...` par curl. Avec `-v`, on voit cet en-tête
passer en Base64 : c'est pour cela qu'il faut HTTPS en production.
