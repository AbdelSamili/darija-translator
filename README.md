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
TranslationService   validation (texte vide, > 2000 caractères, code langue), cache, prompt, mesure de durée
        │                └── TranslationCache (LRU en mémoire)
LlmClient (interface) ◄── LlmClientProducer choisit selon LLM_PROVIDER :
        ├── GeminiClient    java.net.http.HttpClient → API Gemini generateContent
        └── MockLlmClient   réponses simulées, aucun appel réseau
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
| `GEMINI_RETRY_DELAY_MS` | délai avant l'unique nouvelle tentative sur 503 | `2000` |
| `LLM_PROVIDER` | fournisseur LLM : `gemini` ou `mock` | `gemini` |
| `MOCK_DELAY_MS` | délai simulé par le mock | `300` |
| `CACHE_MAX_ENTRIES` | taille max du cache des traductions (0 = désactivé) | `500` |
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

Pour développer sans consommer le quota Gemini (voir « Économiser le quota Gemini ») :

```bat
set LLM_PROVIDER=mock
mvn liberty:dev
```

Le serveur écoute sur `http://localhost:9080`. En mode dev, les modifications du code sont
rechargées automatiquement. Tapez `q` puis Entrée pour arrêter.

Tests unitaires : ils **n'appellent jamais Gemini**. Le LLM est remplacé par un faux client, le client Gemini est
testé avec un faux transport HTTP, et Maven lance les tests avec `GEMINI_API_KEY` vide et `LLM_PROVIDER=mock`.
La sécurité et le CORS sont testés sans conteneur.

```bat
cd backend
mvn test
```

Tests d'intégration de la sécurité (`SecurityIT`). Ils tournent contre le serveur lancé **en mode mock**
(`set LLM_PROVIDER=mock`), pour ne pas consommer de quota. Il faut un utilisateur avec le rôle et un utilisateur
sans rôle (voir « Utilisateurs et rôles » plus bas) :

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
{ "translation": "فين كاينة محطة التران؟", "model": "gemini-3.8-flash", "durationMs": 9024, "cached": false }
```

`cached` vaut `true` quand la traduction vient du cache (aucun appel au LLM).

`GET /api/health` (sans authentification) :

```json
{ "status": "UP", "provider": "gemini", "model": "gemini-3.8-flash", "llmConfigured": true }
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

### Économiser le quota Gemini

L'offre gratuite est très limitée : le 01/12/2026, Google indiquait 20 requêtes par jour pour `gemini-3.8-flash`.
Le service prend trois mesures pour l'économiser :

1. **Fournisseur simulé** (`LLM_PROVIDER=mock`) : aucun appel réseau. Il connaît 10 phrases anglaises courantes
   (« Good morning » → `صباح الخير`, « Where is the train station? » → `فين كاينة لاگار؟`, « Thank you » → `شكرا بزاف`…),
   sans tenir compte de la casse ni de la ponctuation finale. Pour tout autre texte, il renvoie
   `[mock] ترجمة تجريبية : <texte d'origine>`, clairement marqué comme simulé. Il simule un délai de 300 ms.
   `/api/health` indique `"provider": "mock"`. **C'est le mode à utiliser pendant le développement des clients.**
2. **Cache en mémoire** : même texte + même langue source (+ même fournisseur et même modèle) → réponse immédiate,
   `cached: true`, sans appel au LLM. Le cache est LRU, limité à `CACHE_MAX_ENTRIES` entrées (500 par défaut). Il est vidé
   au redémarrage, et les erreurs n'y sont jamais stockées.
3. **Nouvelles tentatives limitées** : **aucune** sur 429 (quota épuisé : réessayer consommerait du quota pour rien) ;
   **une seule** sur 503 (surcharge passagère), après `GEMINI_RETRY_DELAY_MS` (2 s). Les autres erreurs ne sont pas retentées.

Une fois le quota atteint, le service renvoie 429 avec le délai indiqué par Google. Vous pouvez alors passer à un
autre modèle Flash gratuit avec `GEMINI_MODEL` (ex. `gemini-3.6-flash`, qui a son propre quota) ou au mode mock.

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

## Extension Chrome (Manifest V3)

Dossier `chrome-extension/`, en JavaScript sans dépendance ni étape de build (Chrome 116 ou plus récent).

### Fonctionnalités

- **Menu clic droit** : sélectionnez un texte sur une page → clic droit → « Traduire en darija ». Le panneau latéral
  s'ouvre, le texte sélectionné y est copié automatiquement et la traduction démarre.
- **Panneau latéral** (`chrome.sidePanel`) affiché à côté de la page : texte source modifiable, langue source
  (anglais par défaut, ou détection auto), bouton Traduire (ou Ctrl + Entrée), résultat en arabe écrit de droite à
  gauche, bouton Copier, indicateur de chargement, messages d'erreur clairs (serveur arrêté, identifiants incorrects,
  rôle manquant, quota épuisé…). Un clic sur l'icône de l'extension ouvre aussi le panneau.
- **Page d'options** : URL du serveur et identifiants Basic, enregistrés dans `chrome.storage.local`, avec un bouton
  « Tester la connexion » (appelle `/api/health`, puis traduit « Hello » pour vérifier les identifiants).

### Fichiers

| Fichier | Rôle |
|---|---|
| `manifest.json` | déclaration MV3, permissions |
| `background.js` | service worker : crée le menu contextuel, ouvre le panneau et lui transmet le texte sélectionné |
| `sidepanel.html/.css/.js` | panneau latéral |
| `options.html/.css/.js` | page d'options |
| `lib/api.js` | appels REST (`POST /api/translate` avec l'en-tête Basic, `GET /api/health`) et messages d'erreur |
| `lib/settings.js` | lecture et validation des réglages |

Le service worker transmet le texte au panneau de deux façons : un message `chrome.runtime.sendMessage` si le panneau
est déjà ouvert, et `chrome.storage.session` que le panneau lit au chargement s'il vient d'être ouvert.

### Permissions (minimales)

| Permission | Pourquoi |
|---|---|
| `sidePanel` | afficher le panneau latéral |
| `contextMenus` | ajouter « Traduire en darija » au clic droit |
| `storage` | conserver l'URL du serveur et les identifiants |
| `host_permissions: http://localhost:9080/*` | appeler le serveur par défaut, et lui seul |

L'extension ne lit pas les pages (pas de `tabs`, `scripting` ni `activeTab`) : le texte sélectionné lui est fourni par
le menu contextuel. Si vous configurez un autre serveur dans les options, Chrome demande l'autorisation pour **cette seule
origine** (`optional_host_permissions`) au moment de l'enregistrement, et l'accès à l'ancien serveur est retiré.

### Charger l'extension dans Chrome

1. Démarrez le backend (en mode mock pendant le développement) :
   ```bat
   cd backend
   set LLM_PROVIDER=mock
   set TRANSLATOR_USER=alice
   set TRANSLATOR_PASSWORD_HASH=PBKDF2WithHmacSHA512:210000:...
   mvn liberty:dev
   ```
2. Ouvrez `chrome://extensions` et activez le **Mode développeur** (en haut à droite).
3. Cliquez sur **« Charger l'extension non empaquetée »** et choisissez le dossier `chrome-extension` du dépôt.
4. Épinglez l'extension (icône puzzle de la barre d'outils) si vous voulez l'avoir sous la main.
5. Ouvrez les options (bouton « Détails » → « Options de l'extension », ou le lien « Options » du panneau) :
   URL `http://localhost:9080`, utilisateur `alice` et son mot de passe → **Enregistrer** puis **Tester la connexion**.
6. Sur n'importe quelle page, sélectionnez « Good morning », clic droit → « Traduire en darija » : le panneau affiche
   `صباح الخير` (réponse du mock).

Après une modification du code, cliquez sur l'icône ⟳ de l'extension dans `chrome://extensions`, puis fermez et
rouvrez le panneau. Pour déboguer : « Inspecter les vues : service worker » (menu contextuel), clic droit → Inspecter
dans le panneau.

### Dépannage

| Message | Cause probable |
|---|---|
| « Impossible de joindre le serveur » | backend arrêté, ou mauvaise URL dans les options |
| « Identifiants incorrects » | utilisateur ou mot de passe faux (401) |
| « Cet utilisateur n'a pas le rôle translator » | utilisateur sans rôle (403) |
| « L'extension n'a pas l'autorisation d'accéder à … » | URL modifiée sans avoir cliqué sur Enregistrer (permission non accordée) |
| « Quota du modèle de traduction épuisé » | quota Gemini gratuit atteint (429) : passer en `LLM_PROVIDER=mock` |

## Client Python

Dossier `clients/python/` : `client.py` contient la classe `TranslatorClient` (bibliothèque `requests`,
authentification Basic) et une interface en ligne de commande.

### Installation (cmd)

```bat
cd clients\python
python -m venv .venv
.venv\Scripts\activate
pip install -r requirements-dev.txt
```

(`requirements.txt` suffit pour utiliser le client ; `requirements-dev.txt` ajoute `pytest`.)

### Configuration

| Variable | Rôle | Par défaut |
|---|---|---|
| `TRANSLATOR_URL` | URL du service | `http://localhost:9080` |
| `TRANSLATOR_USERNAME` | utilisateur Basic | aucun (obligatoire) |
| `TRANSLATOR_PASSWORD` | mot de passe | aucun (obligatoire) |

### Utilisation

```bat
set TRANSLATOR_USERNAME=alice
set TRANSLATOR_PASSWORD=monMotDePasse
python client.py "Hello, how are you?"
python client.py "Bonjour" --source fr
python client.py "Good morning" --json
echo Thank you | python client.py
```

Pour afficher l'arabe dans la console : `chcp 65001` (le client écrit en UTF-8).

En bibliothèque :

```python
from client import TranslatorClient, TranslatorError

client = TranslatorClient.from_env()          # ou TranslatorClient(url, utilisateur, mot_de_passe)
try:
    result = client.translate("Where is the train station?", source_language="en")
    print(result.translation, result.model, result.duration_ms, result.cached)
except TranslatorError as err:
    print(err)
```

### Erreurs

Chaque cas lève une exception dédiée (toutes héritent de `TranslatorError`) ; la ligne de commande affiche le message
sur la sortie d'erreur et renvoie un code de sortie distinct.

| Cas | Exception | Code de sortie |
|---|---|---|
| serveur injoignable ou délai dépassé | `ServerUnreachableError` | 3 |
| 401 identifiants incorrects | `AuthenticationError` | 4 |
| 403 rôle `translator` manquant | `ForbiddenError` | 4 |
| 429 quota épuisé | `QuotaExceededError` | 5 |
| 502 / 503 erreur ou absence du LLM | `UpstreamError` | 6 |
| texte vide ou trop long, 400 | `InvalidInputError` | 2 |
| identifiants non définis | `ConfigurationError` | 2 |
| autre erreur HTTP | `TranslatorError` | 1 |

### Tests

```bat
cd clients\python
python -m pytest
```

Les tests (28) remplacent `requests.Session` par une fausse session : **aucun appel réseau**, ni au serveur ni à Gemini.
Ils couvrent le succès (URL, corps JSON, identifiants Basic), chaque code d'erreur, le serveur injoignable, le délai
dépassé, la validation, la configuration et la ligne de commande.

## Client PHP

Dossier `clients/php/` : une page web (`index.php`) avec un formulaire. Elle appelle l'API avec l'authentification Basic
(`TranslatorClient.php`), puis affiche la traduction en arabe, de droite à gauche. Aucune dépendance Composer.

### Transport HTTP : flux PHP natifs, sans extension

Par défaut, `TranslatorClient` utilise les **flux PHP natifs** : `file_get_contents()` avec un contexte
`stream_context_create()` (méthode `POST`, en-tête `Authorization: Basic …`, `Content-Type: application/json`,
`ignore_errors` à `true` pour lire le corps JSON des réponses 4xx/5xx, délai maximum). Ces fonctions font partie du cœur
de PHP : **aucune extension à activer** pour appeler le serveur en `http://`. Une URL en `https://` demanderait en plus
l'extension `openssl`.

cURL reste possible avec `'transport' => 'curl'` dans `config.php`, mais n'est utilisé que si l'extension `curl` est
chargée ; sinon le client revient automatiquement aux flux natifs. Sur certains postes Windows, une stratégie de
contrôle des applications bloque le chargement de `php_curl.dll` : avec les flux natifs, ce blocage n'a aucune
conséquence. La page affiche le transport utilisé sous la traduction.

Modules nécessaires, tous présents dans une installation PHP standard sans `php.ini` : `standard`, `json`, `pcre`
(vérification : `php -m`), avec `allow_url_fopen = On` (valeur par défaut).

### Installer PHP et le lancer depuis son chemin winget

```bat
winget install PHP.PHP.8.4
```

winget n'ajoute pas toujours PHP au `PATH`. Dans ce cas, appelez `php.exe` par son chemin complet :

```bat
"%LOCALAPPDATA%\Microsoft\WinGet\Packages\PHP.PHP.8.4_Microsoft.Winget.Source_8wekyb3d8bbwe\php.exe" -v
```

Pour la session cmd en cours, vous pouvez aussi l'ajouter au `PATH` :

```bat
set PATH=%LOCALAPPDATA%\Microsoft\WinGet\Packages\PHP.PHP.8.4_Microsoft.Winget.Source_8wekyb3d8bbwe;%PATH%
php -v
php -m
```

(Si le nom du dossier diffère, cherchez-le avec `dir "%LOCALAPPDATA%\Microsoft\WinGet\Packages" | findstr PHP`.)
PHP 8.1 ou plus récent est requis.

### Configuration

```bat
cd clients\php
copy config.example.php config.php
```

Renseignez `base_url`, `username` et `password` dans `config.php`. Ce fichier est **ignoré par git** ; seul
`config.example.php` est versionné. Chaque valeur peut aussi venir d'une variable d'environnement (`TRANSLATOR_URL`,
`TRANSLATOR_USERNAME`, `TRANSLATOR_PASSWORD`), ce qui évite d'écrire le mot de passe dans un fichier :

```bat
set TRANSLATOR_USERNAME=alice
set TRANSLATOR_PASSWORD=monMotDePasse
```

### Lancement

```bat
cd clients\php
php -S localhost:8000
```

(ou `"%LOCALAPPDATA%\Microsoft\WinGet\Packages\PHP.PHP.8.4_Microsoft.Winget.Source_8wekyb3d8bbwe\php.exe" -S localhost:8000`)

Ouvrez http://localhost:8000, saisissez « Good morning » et cliquez sur Traduire : la page affiche `صباح الخير` (mode mock).
Les erreurs s'affichent avec un message clair :

| Cas | Message |
|---|---|
| serveur arrêté ou mauvaise `base_url` | « Impossible de joindre le serveur … » |
| mauvais mot de passe (401) | « Authentification refusée (401) … » |
| rôle manquant (403), quota (429), erreur du LLM (502/503) | message dédié, avec le détail renvoyé par le serveur |
| texte vide, trop long ou non UTF-8 | message de validation, sans appel au serveur |
| `config.php` absent | « Fichier config.php introuvable … » |

Tout le texte affiché est échappé (`htmlspecialchars`).
