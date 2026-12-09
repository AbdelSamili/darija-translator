# Darija Translator

Web service REST Java qui traduit un texte (en anglais par défaut, ou dans une autre langue) en **darija**, l'arabe
dialectal marocain, à l'aide d'un LLM : **Groq** (modèle `openai/gpt-oss-120b`, offre gratuite), avec **Google
Gemini** disponible en option. Le service est écrit avec **Jakarta
RESTful Web Services**, sécurisé par **Jakarta Security** (authentification HTTP Basic) et tourne sur **Open
Liberty**. Plusieurs clients l'utilisent :

- une **extension Chrome** (Manifest V3) : panneau latéral, menu clic droit « Traduire en darija », lecture à voix
  haute et dictée ;
- un **client PHP** (page web) ;
- un **client Python** (bibliothèque + ligne de commande) ;
- une **application mobile React Native** (Expo), testée sur iPhone avec Expo Go, avec lecture à voix haute.

Projet réalisé dans le cadre du Mini Project 2 « LLM-powered RESTful Web Service » (cours du Pr. Nfaoui).

## Captures d'écran

| Extension Chrome : panneau latéral | Extension Chrome : options |
|---|---|
| ![Panneau latéral de l'extension](docs/screenshots/extension-panneau.png) | ![Page d'options de l'extension](docs/screenshots/extension-options.png) |

![Client PHP](docs/screenshots/client-php.png)

Ces captures ont été faites avec le serveur en **mode mock** (`mock-darija`), sur un serveur de test lancé sur le
port 9181 (d'où l'URL des options) ; en usage normal, l'URL est `http://localhost:9080`. Les captures de
l'application mobile se font directement sur l'iPhone (voir [Application mobile](#application-mobile-react-native--expo)).

## Sommaire

1. [Architecture](#architecture)
2. [Prérequis](#prérequis)
3. [Obtenir une clé API Groq](#obtenir-une-clé-api-groq) (et, en option, [Gemini](#obtenir-une-clé-api-gemini-option))
4. [Démarrage rapide (mode mock)](#démarrage-rapide-mode-mock)
5. [Backend (service REST)](#backend-service-rest)
6. [Extension Chrome](#extension-chrome-manifest-v3)
7. [Client Python](#client-python)
8. [Client PHP](#client-php)
9. [Application mobile](#application-mobile-react-native--expo)
10. [Lecture à voix haute et traduction vocale](#lecture-à-voix-haute-et-traduction-vocale)
11. [Sécurité](#sécurité)
12. [Limites connues](#limites-connues)
13. [Tests](#tests)
14. [Structure du dépôt](#structure-du-dépôt)

## Architecture

Tous les clients appellent la même ressource REST, `POST /api/translate`, en HTTP/JSON avec l'en-tête
`Authorization: Basic`. Le service vérifie l'identité (Jakarta Security + `TranslatorIdentityStore`), regarde dans
son cache, puis appelle le LLM. Le LLM est choisi au démarrage par la variable `LLM_PROVIDER` :

- `groq` (**par défaut**) : l'API Groq compatible OpenAI (`POST /openai/v1/chat/completions`), modèle
  `openai/gpt-oss-120b` ;
- `gemini` (option) : l'API Google Gemini (`generateContent`) ;
- `mock` : un faux LLM, sans réseau ni quota, utilisé pendant le développement.

```
TranslatorResource (POST /api/translate)    HealthResource (GET /api/health)
        │
TranslationService   validation (texte vide, > 2000 caractères, code langue), cache, prompt, mesure de durée
        │                └── TranslationCache (LRU en mémoire)
LlmClient (interface commune) ◄── LlmClientProducer choisit selon LLM_PROVIDER :
        ├── GroqClient      java.net.http.HttpClient → API Groq chat/completions (défaut)
        ├── GeminiClient    java.net.http.HttpClient → API Gemini generateContent (option)
        └── MockLlmClient   réponses simulées, aucun appel réseau
```

`LlmClient` est l'interface commune des fournisseurs (`generate(consigne système, message utilisateur)`,
`providerName()`, `modelName()`, `isConfigured()`). Le prompt de traduction (`TranslationService.SYSTEM_INSTRUCTION`)
est le même pour tous : Groq le reçoit comme message `system`, Gemini comme `systemInstruction`. Changer de
fournisseur ne change **rien** au contrat REST : même URL, même JSON, même authentification Basic.

Les diagrammes UML ci-dessous sont écrits en PlantUML (`docs/uml/*.puml`). Ils reprennent les noms réels des
classes, méthodes et fichiers du dépôt.

### Déploiement

Open Liberty (port 9080) sur le PC, ses clients (extension Chrome, PHP sur le port 8000, Python, iPhone avec Expo Go)
en HTTP/JSON avec `Authorization: Basic`, et l'API Groq externe en HTTPS (ou l'API Gemini, en option).

![Diagramme de déploiement](docs/uml/deploiement.png)

### Classes du backend

Paquetages `rest`, `rest.dto`, `service`, `llm`, `security`, `config` et `error` : injections CDI, choix du
fournisseur par `LlmClientProducer` (`GroqClient`, `GeminiClient` ou `MockLlmClient`), cache LRU, `TranslatorIdentityStore` et
mécanisme Basic, hiérarchie des exceptions et leur traduction en codes HTTP.

![Diagramme de classes](docs/uml/classes.png)

### Séquence : traduire une sélection depuis l'extension

Sélection, clic droit, ouverture du panneau latéral, appel authentifié, vérification de l'identité, cache,
appel à Groq (une seule nouvelle tentative sur 503), affichage puis lecture à voix haute.

![Diagramme de séquence](docs/uml/sequence.png)

### Cas d'utilisation

« Traduire un texte » et « Traduire une sélection » incluent « S'authentifier (Basic) ». « Dicter » et « Écouter »
étendent « Traduire un texte ». « Configurer l'URL et les identifiants » est un cas séparé.

![Diagramme de cas d'utilisation](docs/uml/cas-utilisation.png)

### Régénérer les diagrammes (cmd)

Prérequis : Java et [`plantuml.jar`](https://github.com/plantuml/plantuml/releases/latest) (par exemple dans
`%USERPROFILE%\tools\plantuml\`, hors du dépôt). Graphviz n'est pas nécessaire : les fichiers utilisent le moteur
de mise en page intégré Smetana (`!pragma layout smetana`).

```bat
cd docs\uml
java -DPLANTUML_LIMIT_SIZE=8192 -jar "%USERPROFILE%\tools\plantuml\plantuml.jar" -tpng -charset UTF-8 *.puml
```

`PLANTUML_LIMIT_SIZE` évite que le diagramme de classes, plus large que 4096 px, soit tronqué.

## Prérequis

Toutes les commandes de ce README sont données pour **cmd** (Invite de commandes Windows).

| Partie | Outils | Versions testées |
|---|---|---|
| Backend | JDK 21 ou plus récent, Maven 3.9+ | JDK 25, Maven 3.9.14 |
| Extension Chrome | Google Chrome 116 ou plus récent | Chrome 158 |
| Client Python | Python 3.9 ou plus récent | Python 3.11 |
| Client PHP | PHP 8.1 ou plus récent (aucune extension nécessaire) | PHP 8.4 |
| Application mobile | Node.js 20 ou plus récent, npm ; Expo Go (SDK 58) sur le téléphone | Node.js 24, iPhone |
| Mode Groq (défaut) | une clé API Groq gratuite | `openai/gpt-oss-120b` |
| Mode Gemini (option) | une clé API Gemini gratuite | `gemini-3.8-flash` |

Seul le backend est indispensable. Chaque client est indépendant des autres.

## Obtenir une clé API Groq

La clé est nécessaire pour le **mode Groq** (le mode par défaut). Le mode mock fonctionne sans clé.

1. Ouvrez https://console.groq.com et connectez-vous (compte Google, GitHub ou e-mail). L'offre gratuite ne demande
   pas de carte bancaire.
2. Menu **API Keys** (https://console.groq.com/keys) → **Create API Key**, donnez-lui un nom (ex. `darija-translator`).
3. Copiez la clé tout de suite (elle commence par `gsk_…` et n'est affichée qu'une fois).
4. Ne l'écrivez **jamais** dans le code, `server.xml`, `server.env` ni un fichier versionné. Le serveur la lit
   **uniquement** dans la variable d'environnement `GROQ_API_KEY`, définie dans la fenêtre cmd qui lance le serveur :

   ```bat
   set GROQ_API_KEY=votre-cle
   ```

   Elle est envoyée à Groq dans l'en-tête `Authorization: Bearer …` et n'est jamais journalisée.

### Quota gratuit de Groq

L'offre gratuite de Groq est limitée **par modèle** : requêtes par minute (RPM) et par jour (RPD), jetons par minute
(TPM) et par jour (TPD). À titre indicatif, la page *Rate Limits* de la documentation Groq (consultée le 09/12/2026)
indique pour `openai/gpt-oss-120b` : **30 requêtes/min, 1 000 requêtes/jour, 8 000 jetons/min, 200 000 jetons/jour**,
soit bien plus que les 20 requêtes/jour de Gemini. Ces valeurs changent : les limites exactes de **votre** compte
sont affichées dans la console, https://console.groq.com/settings/limits. Une traduction courte consomme quelques
centaines de jetons (consigne + texte + raisonnement `low` + réponse). Au-delà du quota, Groq répond 429 avec un
en-tête `Retry-After`, que le service renvoie au client (voir [Erreurs](#erreurs)).

## Obtenir une clé API Gemini (option)

La clé n'est nécessaire que pour le **mode Gemini** (`LLM_PROVIDER=gemini`).

1. Ouvrez https://aistudio.google.com/apikey et connectez-vous avec un compte Google.
2. Cliquez sur **Create API key** (« Créer une clé API ») et choisissez ou créez un projet Google Cloud.
   L'offre gratuite ne demande pas de carte bancaire.
3. Copiez la clé (elle commence par `AIza…`).
4. Ne l'écrivez **jamais** dans le code ni dans un fichier versionné. Le serveur la lit **uniquement** dans la
   variable d'environnement `GEMINI_API_KEY`, définie dans la fenêtre cmd qui lance le serveur :

   ```bat
   set GEMINI_API_KEY=votre-cle
   ```

`.env.example` liste toutes les variables utiles. C'est un **aide-mémoire** : ni Maven ni Liberty ne lisent de
fichier `.env`. Les variables se définissent avec `set` dans la fenêtre cmd du serveur. Si vous recopiez
`.env.example` en `.env` pour garder vos valeurs sous la main, ce fichier est ignoré par git.

## Démarrage rapide (mode mock)

Pour tout essayer sans clé ni quota (ni Groq, ni Gemini) :

```bat
cd backend
mvn compile
java -cp target\classes ma.darija.translator.security.PasswordHasher monMotDePasse
```

Copiez le hash affiché (`PBKDF2WithHmacSHA512:210000:...`), puis, **dans la même fenêtre** :

```bat
set LLM_PROVIDER=mock
set TRANSLATOR_USER=alice
set TRANSLATOR_PASSWORD_HASH=PBKDF2WithHmacSHA512:210000:...
mvn liberty:dev
```

Quand la console affiche `The defaultServer server is ready`, vérifiez dans une **autre** fenêtre cmd :

```bat
chcp 65001
curl http://localhost:9080/api/health
curl -u alice:monMotDePasse -X POST http://localhost:9080/api/translate -H "Content-Type: application/json" -d "{\"text\":\"Good morning\"}"
```

La deuxième commande renvoie `{"cached":false,"durationMs":301,"model":"mock-darija","translation":"صباح الخير"}`.
Il ne reste qu'à brancher un client : [extension Chrome](#extension-chrome-manifest-v3),
[Python](#client-python), [PHP](#client-php) ou [mobile](#application-mobile-react-native--expo).

## Backend (service REST)

Jakarta EE 10 (Jakarta REST 3.1, CDI 4.0, JSON-B 3.0, Jakarta Security 3.0) sur Open Liberty,
packaging `war`. Features Liberty : `restfulWS-3.1`, `appSecurity-5.0`, `cdi-4.0`, `jsonb-3.0`, `jsonp-2.1`,
`servlet-6.0`. `POST /api/translate` exige une authentification Basic avec le rôle `translator` ;
`GET /api/health` reste public.

`TranslatorExceptionMapper` convertit toutes les exceptions en réponse JSON. Côté sécurité, `SecurityConfig`
(`@BasicAuthenticationMechanismDefinition`) délègue à `TranslatorIdentityStore` (IdentityStore personnalisée),
qui s'appuie sur `UserRepository` (utilisateurs lus depuis l'environnement ou un fichier, mots de passe hachés avec
`PasswordHasher`). `CorsFilter` gère le CORS.

### Variables d'environnement

| Variable | Rôle | Par défaut |
|---|---|---|
| `LLM_PROVIDER` | fournisseur LLM : `groq`, `gemini` ou `mock` | `groq` |
| `GROQ_API_KEY` | clé API Groq (obligatoire en mode Groq) | aucune → 503 |
| `GROQ_MODEL` | modèle Groq | `openai/gpt-oss-120b` (dans `translator.properties`) |
| `GROQ_TIMEOUT_SECONDS` | délai max d'un appel HTTP à Groq, en secondes | `15` |
| `GROQ_REASONING_EFFORT` | `reasoning_effort` envoyé (`low`, `medium`, `high`) ; `none` = non envoyé | `low` |
| `GROQ_MAX_TOKENS` | `max_completion_tokens` (réponse, raisonnement compris) | `2048` |
| `GROQ_TEMPERATURE` | température (basse = traduction fidèle) | `0.2` |
| `GROQ_RETRY_DELAY_MS` | délai avant l'unique nouvelle tentative sur 503 | `1000` |
| `GEMINI_API_KEY` | clé API Gemini (obligatoire en mode Gemini) | aucune → 503 |
| `GEMINI_MODEL` | modèle Gemini | `gemini-3.8-flash` (dans `translator.properties`) |
| `GEMINI_TIMEOUT_SECONDS` | délai max d'un appel HTTP à Gemini, en secondes | `30` |
| `GEMINI_THINKING_LEVEL` | niveau de raisonnement (thinking) demandé au modèle ; `none` = défaut du modèle | `low` |
| `GEMINI_RETRY_DELAY_MS` | délai avant l'unique nouvelle tentative sur 503 | `2000` |
| `MOCK_DELAY_MS` | délai simulé par le mock | `300` |
| `CACHE_MAX_ENTRIES` | taille max du cache des traductions (0 = désactivé) | `500` |
| `TRANSLATION_MAX_LENGTH` | longueur max du texte | `2000` |
| `TRANSLATOR_USER` | utilisateur principal (rôle `translator`) | aucun |
| `TRANSLATOR_PASSWORD_HASH` | hash PBKDF2 de son mot de passe | aucun |
| `TRANSLATOR_USERS_FILE` | fichier d'utilisateurs supplémentaires (facultatif) | aucun |
| `CORS_ALLOWED_ORIGINS` | origines CORS autorisées | `chrome-extension://*,http://localhost:*,http://127.0.0.1:*` |

Le modèle Groq par défaut est `openai/gpt-oss-120b`. S'il est retiré ou si son quota est épuisé, il suffit de
définir `GROQ_MODEL` (par exemple `set GROQ_MODEL=openai/gpt-oss-20b`), sans toucher au code. Pour un modèle qui
n'accepte pas `reasoning_effort`, ajoutez `set GROQ_REASONING_EFFORT=none`.

#### Groq : requête, raisonnement et délai d'appel

`GroqClient` envoie à `https://api.groq.com/openai/v1/chat/completions` :

```json
{
  "model": "openai/gpt-oss-120b",
  "messages": [
    { "role": "system", "content": "Tu es un traducteur expert en darija marocaine… (consigne de traduction)" },
    { "role": "user", "content": "Langue source : en.\nTexte à traduire en darija marocaine (entre les balises) :\n<texte>\nGood morning\n</texte>" }
  ],
  "temperature": 0.2,
  "max_completion_tokens": 2048,
  "stream": false,
  "reasoning_effort": "low"
}
```

et lit la traduction dans `choices[0].message.content`. `gpt-oss-120b` est un modèle qui raisonne avant de répondre :
`reasoning_effort: "low"` limite ce raisonnement, inutile pour une traduction, et accélère la réponse.
`max_completion_tokens` (le successeur de `max_tokens` dans l'API compatible OpenAI) compte aussi les jetons de
raisonnement : 2048 laisse de la marge pour un texte de 2 000 caractères. Si la limite est atteinte avant la réponse
(`finish_reason: "length"`), le message d'erreur propose d'augmenter `GROQ_MAX_TOKENS`.

Le délai maximum d'**un** appel à Groq vaut **15 s** (`GROQ_TIMEOUT_SECONDS`). Avec l'unique nouvelle tentative sur
503 (après 1 s), une requête dure au plus 15 + 1 + 15 = 31 s, sous les 35 s d'attente des clients. Comme pour Gemini,
chaque appel est journalisé avec son temps de réponse (jamais la clé) :

```
I Fournisseur LLM actif : groq (modèle openai/gpt-oss-120b)
I Groq : délai max d'un appel 15 s (GROQ_TIMEOUT_SECONDS), reasoning_effort "low" (GROQ_REASONING_EFFORT), max_completion_tokens 2048 (GROQ_MAX_TOKENS)
I Appel Groq (modèle openai/gpt-oss-120b, tentative 1) : HTTP 200 en 812 ms
```

Si `GROQ_API_KEY` manque, un avertissement s'affiche **dès le démarrage** :

```
W Fournisseur LLM groq : GROQ_API_KEY n'est pas définie. POST /api/translate renverra 503 (LLM_NOT_CONFIGURED). …
```

#### Gemini (option) : modèle, raisonnement et délai d'appel

Le modèle Gemini par défaut est `gemini-3.8-flash` : c'est le Flash stable disponible dans l'offre gratuite
(documentation Google consultée le 01/12/2026). `gemini-2.5-flash` est déprécié. Si le modèle
gratuit change, il suffit de définir `GEMINI_MODEL`, sans toucher au code.

Les modèles Gemini 3 « réfléchissent » avant de répondre (*thinking*), ce qui peut rallonger fortement le temps de
réponse ; avec le niveau par défaut de `gemini-3.8-flash` (`medium`), `/api/translate` pouvait renvoyer
`502 « Gemini n'a pas répondu à temps »`. Une traduction n'a pas besoin de raisonnement : le service envoie donc
`"generationConfig": {"thinkingConfig": {"thinkingLevel": "low"}}`. `low` est le niveau le plus bas accepté par
`gemini-3.8-flash` (il n'accepte pas `minimal`, et le raisonnement ne peut pas y être complètement désactivé).
Avec `gemini-3.6-flash`, on peut descendre à `set GEMINI_THINKING_LEVEL=minimal`.
`thinkingBudget` n'est pas utilisé : il est déprécié, et l'envoyer avec `thinkingLevel` provoque une erreur 400.

Le délai maximum d'**un** appel à Gemini vaut **30 s** (`gemini.timeout.seconds` dans `translator.properties`),
modifiable avec `set GEMINI_TIMEOUT_SECONDS=45`. Avec la nouvelle tentative sur 503, une requête peut durer
au plus 2 × 30 s + 2 s. Les clients (extension, mobile, PHP) attendent 35 s : si vous augmentez ce délai, un
client peut abandonner avant le serveur.

Le délai et le niveau de raisonnement sont affichés au démarrage, et chaque appel est journalisé avec son temps de
réponse (console de `mvn liberty:dev` et `target\liberty\wlp\usr\servers\defaultServer\logs\messages.log`) :

```
I Gemini : délai max d'un appel 30 s (GEMINI_TIMEOUT_SECONDS), raisonnement "low" (GEMINI_THINKING_LEVEL)
I Appel Gemini (modèle gemini-3.8-flash, tentative 1) : HTTP 200 en 1834 ms
W Appel Gemini (modèle gemini-3.8-flash, tentative 1) : pas de réponse après 30012 ms (délai max GEMINI_TIMEOUT_SECONDS = 30 s)
```

Les variables ne sont lues **qu'au démarrage** : après un `set`, il faut redémarrer le serveur (`q` puis Entrée,
puis `mvn liberty:dev`). Les `set` ne valent que pour la fenêtre cmd où ils ont été tapés.

### Lancer en mode mock (développement)

C'est le [démarrage rapide](#démarrage-rapide-mode-mock) : `set LLM_PROVIDER=mock`, l'utilisateur et son hash, puis
`mvn liberty:dev` dans `backend`. Le serveur écoute sur `http://localhost:9080` (et sur toutes les interfaces
réseau, pour le téléphone). En mode dev, les modifications du code sont rechargées automatiquement. Tapez `q` puis
Entrée pour arrêter. **C'est le mode à utiliser pendant le développement des clients.**

### Lancer en mode Groq (mode par défaut)

1. Arrêtez le serveur s'il tourne (`q` puis Entrée dans la fenêtre de `mvn liberty:dev`).
2. Dans **une seule fenêtre cmd** :

   ```bat
   cd backend
   set LLM_PROVIDER=groq
   set GROQ_API_KEY=votre-cle
   rem facultatif : autre modèle Groq si le quota du modèle par défaut est épuisé
   rem set GROQ_MODEL=openai/gpt-oss-20b
   set TRANSLATOR_USER=alice
   set TRANSLATOR_PASSWORD_HASH=PBKDF2WithHmacSHA512:210000:...
   mvn liberty:dev
   ```

   (`set LLM_PROVIDER=` sans valeur revient aussi à `groq`, la valeur par défaut.)
3. Vérifiez dans une autre fenêtre : `curl http://localhost:9080/api/health` doit afficher `"provider":"groq"`,
   `"model":"openai/gpt-oss-120b"` et `"llmConfigured":true`. Avec `"llmConfigured":false`, la clé n'est pas vue
   par le serveur (mauvaise fenêtre cmd) : les traductions renverraient 503.
4. Traduisez :

   ```bat
   chcp 65001
   curl -u alice:monMotDePasse -X POST http://localhost:9080/api/translate -H "Content-Type: application/json" -d "{\"text\":\"Where is the nearest pharmacy? I need medicine for my mother.\",\"sourceLanguage\":\"en\"}"
   ```

5. Les clients (extension, PHP, Python, mobile) n'ont **rien à changer** : même URL, mêmes identifiants. La réponse
   indique maintenant `"model":"openai/gpt-oss-120b"` au lieu de `mock-darija`.

**Le cache économise le quota pendant une démo** : retraduire la même phrase avec la même langue source renvoie
immédiatement `"cached": true`, **sans appel au LLM ni consommation de quota**. Astuce : traduisez une fois les
phrases prévues pour la démo (une requête chacune), puis rejouez-les autant que nécessaire. Le cache est en mémoire :
il est vidé au redémarrage. Il distingue le fournisseur et le modèle, donc une traduction simulée n'est jamais
resservie en mode Groq ou Gemini.

### Lancer en mode Gemini (option)

1. Arrêtez le serveur s'il tourne (`q` puis Entrée dans la fenêtre de `mvn liberty:dev`).
2. Dans **une seule fenêtre cmd** :

   ```bat
   cd backend
   set LLM_PROVIDER=gemini
   set GEMINI_API_KEY=votre-cle
   rem facultatif : changer de modèle Flash gratuit si le quota du modèle par défaut est épuisé
   set GEMINI_MODEL=gemini-3.8-flash
   set TRANSLATOR_USER=alice
   set TRANSLATOR_PASSWORD_HASH=PBKDF2WithHmacSHA512:210000:...
   mvn liberty:dev
   ```

   (`LLM_PROVIDER=gemini` est obligatoire : sans valeur, le serveur utilise Groq.)
3. Vérifiez : `curl http://localhost:9080/api/health` doit afficher `"provider":"gemini"` et `"llmConfigured":true`.
   Avec `"llmConfigured":false`, la clé n'est pas vue par le serveur (mauvaise fenêtre cmd) : les traductions
   renverraient 503.
4. Les clients (extension, PHP, Python, mobile) n'ont **rien à changer** : même URL, mêmes identifiants. La réponse
   indique maintenant le modèle Gemini au lieu de `mock-darija`.

Pour revenir à Groq : `q`, puis `set LLM_PROVIDER=groq` et `mvn liberty:dev`. Pour revenir au mode mock : `q`, puis `set LLM_PROVIDER=mock` et `mvn liberty:dev`.

### Jar exécutable (conteneur embarqué)

Liberty peut produire un jar autonome qui contient le serveur et l'application :

```bat
cd backend
mvn clean package liberty:create liberty:install-feature liberty:deploy liberty:package -Dinclude=runnable -DskipTests
```

Le jar est créé dans `backend\target\darija-translator.jar` (environ 50 Mo). Pour le lancer, définissez les mêmes
variables que pour `mvn liberty:dev`, **plus `keystore_password`** : en mode dev, le plugin Maven génère ce mot de
passe tout seul, mais `java -jar` ne le reçoit pas, et Liberty refuse alors de démarrer la sécurité
(`CWWKS4118E: LTPA configuration error`). Une valeur aléatoire suffit :

```bat
set LLM_PROVIDER=mock
set TRANSLATOR_USER=alice
set TRANSLATOR_PASSWORD_HASH=PBKDF2WithHmacSHA512:210000:...
set keystore_password=une-valeur-aleatoire-longue
java -jar target\darija-translator.jar
```

- Construisez le jar après un `mvn clean`, comme ci-dessus. Sinon, il embarque les clés générées par une exécution
  précédente de `liberty:dev`, chiffrées avec un autre mot de passe (`CWPKI0033E: keystore password was incorrect`).
- Le jar écoute aussi sur le port 9080 : arrêtez `mvn liberty:dev` avant de le lancer.
- Le jar contient des fichiers générés (dont `server.env`) : il reste dans `target/`, ignoré par git, et ne se
  partage pas tel quel.

### API

`POST /api/translate`

```json
{ "text": "Where is the train station?", "sourceLanguage": "en" }
```

`sourceLanguage` est facultatif : s'il est absent, le modèle détecte la langue. Réponse :

```json
{ "translation": "فين كاينة محطة التران؟", "model": "openai/gpt-oss-120b", "durationMs": 905, "cached": false }
```

`cached` vaut `true` quand la traduction vient du cache (aucun appel au LLM).

`GET /api/health` (sans authentification) :

```json
{ "status": "UP", "provider": "groq", "model": "openai/gpt-oss-120b", "llmConfigured": true }
```

### Erreurs

Toutes les erreurs ont la forme `{"status": 400, "error": "INVALID_INPUT", "message": "..."}`.

| HTTP | `error` | Cause |
|---|---|---|
| 400 | `INVALID_INPUT` | texte vide, texte de plus de 2 000 caractères, `sourceLanguage` mal formé |
| 400 | `INVALID_JSON` | corps JSON illisible |
| 401 | `UNAUTHORIZED` | identifiants absents ou incorrects (avec l'en-tête `WWW-Authenticate: Basic realm="darija-translator"`) |
| 403 | `FORBIDDEN` | utilisateur authentifié sans le rôle `translator` |
| 429 | `LLM_QUOTA_EXCEEDED` | quota gratuit du LLM dépassé (Groq ou Gemini) ; si Groq indique un délai, il est dans le message et dans l'en-tête `Retry-After` |
| 502 | `LLM_ERROR` | erreur du LLM : 5xx ou surcharge persistante, délai `GROQ_TIMEOUT_SECONDS` (ou `GEMINI_TIMEOUT_SECONDS`) dépassé, réponse vide, bloquée ou illisible |
| 503 | `LLM_NOT_CONFIGURED` | clé du fournisseur actif non définie (`GROQ_API_KEY` / `GEMINI_API_KEY`), ou **clé refusée par Groq (401)** |

Une clé Groq invalide donne volontairement **503** et non 401 : pour les clients, 401 signifie « identifiants Basic
incorrects » et les renverrait vers leurs réglages, alors que le problème est la configuration du serveur. Exemples :

```
429  {"error":"LLM_QUOTA_EXCEEDED","message":"Quota Groq dépassé, réessayez dans 12 s. (Rate limit reached for model …)","status":429}   + en-tête Retry-After: 12
503  {"error":"LLM_NOT_CONFIGURED","message":"Groq a refusé la clé API (HTTP 401) : vérifiez la variable GROQ_API_KEY. (Invalid API Key)","status":503}
502  {"error":"LLM_ERROR","message":"Groq n'a pas répondu à temps (délai max : 15 s, réglable avec GROQ_TIMEOUT_SECONDS).","status":502}
```

### Économiser le quota du LLM

Les offres gratuites sont limitées : Groq (voir [Quota gratuit de Groq](#quota-gratuit-de-groq)) et surtout Gemini
(le 01/12/2026, Google indiquait 20 requêtes par jour pour `gemini-3.8-flash`). Le service prend trois mesures pour
économiser le quota :

1. **Fournisseur simulé** (`LLM_PROVIDER=mock`) : aucun appel réseau. Il connaît 10 phrases anglaises courantes
   (« Good morning » → `صباح الخير`, « Where is the train station? » → `فين كاينة لاگار؟`, « Thank you » → `شكرا بزاف`…),
   sans tenir compte de la casse ni de la ponctuation finale. Pour tout autre texte, il renvoie
   `[mock] ترجمة تجريبية : <texte d'origine>`, clairement marqué comme simulé. Il simule un délai de 300 ms.
   Le texte d'origine est entouré des caractères Unicode d'**isolation bidirectionnelle** `U+2068` (FSI, *First
   Strong Isolate*) et `U+2069` (PDI, *Pop Directional Isolate*). Sans eux, l'algorithme bidi place le texte anglais
   (gauche → droite) dans le paragraphe arabe (droite → gauche) et mélange l'ordre des mots et de la ponctuation
   (par exemple, le « ! » final de « Hello there, friend! » s'affichait au début du texte anglais). Avec
   l'isolation, le texte anglais s'affiche d'un bloc, dans le bon ordre, dans l'extension, l'app mobile et le client
   PHP. Les clients retirent ces caractères avant la lecture à voix haute. `/api/health` indique `"provider": "mock"`.
2. **Cache en mémoire** : même texte + même langue source (+ même fournisseur et même modèle) → réponse immédiate,
   `cached: true`, sans appel au LLM. Le cache est LRU, limité à `CACHE_MAX_ENTRIES` entrées (500 par défaut). Il est
   vidé au redémarrage, et les erreurs n'y sont jamais stockées.
3. **Nouvelles tentatives limitées** : **aucune** sur 429 (quota épuisé : réessayer consommerait du quota pour rien) ;
   **une seule** sur 503 (surcharge passagère), après `GROQ_RETRY_DELAY_MS` (1 s) ou `GEMINI_RETRY_DELAY_MS` (2 s).
   Les autres erreurs (401, 5xx autres que 503, délai dépassé) ne sont pas retentées.

Une fois le quota atteint, le service renvoie 429 avec le délai indiqué par le fournisseur. Vous pouvez alors passer à
un autre modèle (`GROQ_MODEL`, chaque modèle Groq a son propre quota ; ou `GEMINI_MODEL`), à l'autre fournisseur
(`LLM_PROVIDER=gemini`) ou au mode mock.

### Tester avec curl (cmd)

Pour afficher correctement l'arabe dans la console : `chcp 65001`. Remplacez `monMotDePasse` par le mot de passe
dont vous avez généré le hash. Les exemples 403 supposent un utilisateur `bob` sans rôle (voir
[Utilisateurs et rôles](#utilisateurs-et-rôles)).

```bat
curl http://localhost:9080/api/health

rem Bons identifiants -> 200
curl -u alice:monMotDePasse -X POST http://localhost:9080/api/translate -H "Content-Type: application/json" -d "{\"text\":\"Hello, how are you today?\",\"sourceLanguage\":\"en\"}"

rem Même requête -> 200 avec "cached":true (aucun appel au LLM)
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

`-u utilisateur:motdepasse` fait construire l'en-tête `Authorization: Basic ...` par curl. Avec `-v`, on voit cet
en-tête passer en Base64 : c'est pour cela qu'il faut HTTPS en production.

### Collection Postman

`docs/postman/darija-translator.postman_collection.json` :

1. Dans Postman : **Import** → choisir le fichier.
2. Ouvrir la collection → onglet **Variables** → renseigner `baseUrl` (`http://localhost:9080`), `username`,
   `password`, `noRoleUser` et `noRolePassword` (aucun mot de passe n'est enregistré dans le fichier versionné).
3. **Run collection** : chaque requête vérifie le code attendu (200, 401, 403, 400, 204).

## Extension Chrome (Manifest V3)

Dossier `chrome-extension/`, en JavaScript sans dépendance ni étape de build (Chrome 116 ou plus récent).

### Fonctionnalités

- **Menu clic droit** : sélectionnez un texte sur une page → clic droit → « Traduire en darija ». Le panneau latéral
  s'ouvre, le texte sélectionné y est copié automatiquement et la traduction démarre.
- **Panneau latéral** (`chrome.sidePanel`) affiché à côté de la page : texte source modifiable, langue source
  (anglais par défaut, ou détection auto), bouton Traduire (ou Ctrl + Entrée), résultat en arabe écrit de droite à
  gauche, bouton Copier, indicateur de chargement, messages d'erreur clairs (serveur arrêté, identifiants incorrects,
  rôle manquant, quota épuisé…). Un clic sur l'icône de l'extension ouvre aussi le panneau.
- **Lecture à voix haute** : bouton « Écouter » à côté de « Copier » (`speechSynthesis`, voir
  [Lecture à voix haute](#lecture-à-voix-haute-et-traduction-vocale)).
- **Traduction vocale** : bouton « Dicter » (micro). La reconnaissance vocale du navigateur (Web Speech API,
  `webkitSpeechRecognition`) remplit le texte source pendant que vous parlez, dans la langue choisie dans le menu ;
  après une pause (ou un clic sur « Stop »), la traduction démarre puis est lue automatiquement à voix haute.
- **Page d'options** : URL du serveur et identifiants Basic, enregistrés dans `chrome.storage.local`, avec un bouton
  « Tester la connexion » (appelle `/api/health`, puis traduit « Hello » pour vérifier les identifiants).

### Charger l'extension dans Chrome

1. Démarrez le backend (voir [Démarrage rapide](#démarrage-rapide-mode-mock)).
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

### Fichiers

| Fichier | Rôle |
|---|---|
| `manifest.json` | déclaration MV3, permissions |
| `background.js` | service worker : crée le menu contextuel, ouvre le panneau et lui transmet le texte sélectionné |
| `sidepanel.html/.css/.js` | panneau latéral |
| `options.html/.css/.js` | page d'options |
| `lib/api.js` | appels REST (`POST /api/translate` avec l'en-tête Basic, `GET /api/health`) et messages d'erreur |
| `lib/settings.js` | lecture et validation des réglages |
| `lib/speech.js` | synthèse vocale (choix de la voix arabe) et aide à la reconnaissance vocale |
| `mic-permission.html/.js` | page qui demande l'autorisation du micro (voir ci-dessous) |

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
le menu contextuel. Si vous configurez un autre serveur dans les options, Chrome demande l'autorisation pour **cette
seule origine** (`optional_host_permissions`) au moment de l'enregistrement, et l'accès à l'ancien serveur est retiré.

La lecture à voix haute et la dictée n'ajoutent **aucune permission** au manifeste : `speechSynthesis` et
`webkitSpeechRecognition` sont des API web (la permission `tts` ne servirait que pour `chrome.tts`, non utilisé).

#### Autorisation du micro dans une extension

Le micro est une autorisation du navigateur, pas du manifeste. Dans un **panneau latéral**, Chrome n'affiche pas la
fenêtre de demande : la reconnaissance échoue tout de suite (`not-allowed`). L'extension procède donc ainsi :

1. au clic sur « Dicter », le panneau vérifie l'état avec `navigator.permissions.query({ name: "microphone" })` ;
2. si le micro n'est pas encore autorisé, il ouvre la page `mic-permission.html` de l'extension dans un onglet
   (`chrome.tabs.create`, sans permission `tabs`) ;
3. sur cette page, le bouton « Autoriser le micro » appelle `getUserMedia({ audio: true })` : Chrome affiche sa demande
   normale. L'autorisation est accordée à l'origine `chrome-extension://<id>`, donc **valable aussi pour le panneau**.
   Le flux audio est coupé immédiatement : le micro n'est utilisé que pendant la dictée ;
4. on revient au panneau et on clique à nouveau sur « Dicter » (une seule fois suffit, l'autorisation est mémorisée).

En cas de refus, la page explique comment réautoriser (icône à gauche de la barre d'adresse → Micro, ou
`chrome://settings/content/microphone`).

### Dépannage

| Message | Cause probable |
|---|---|
| « Impossible de joindre le serveur » | backend arrêté, ou mauvaise URL dans les options |
| « Identifiants incorrects » | utilisateur ou mot de passe faux (401) |
| « Cet utilisateur n'a pas le rôle translator » | utilisateur sans rôle (403) |
| « L'extension n'a pas l'autorisation d'accéder à … » | URL modifiée sans avoir cliqué sur Enregistrer (permission non accordée) |
| « Quota du modèle de traduction épuisé » | quota gratuit Groq (ou Gemini) atteint (429) : attendre, changer de `GROQ_MODEL` ou passer en `LLM_PROVIDER=mock` |
| « Le modèle de traduction n'est pas configuré sur le serveur » | `GROQ_API_KEY` absente ou refusée par Groq (503) |
| « Aucune voix arabe n'est installée » | installer la voix arabe de Windows (voir plus bas) |
| « Aucune parole détectée » | parler juste après le clic sur « Dicter » ; vérifier le micro sélectionné dans Chrome |
| « … nécessite une connexion Internet » | la reconnaissance vocale de Chrome passe par les serveurs de Google |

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
chcp 65001
set TRANSLATOR_USERNAME=alice
set TRANSLATOR_PASSWORD=monMotDePasse
python client.py "Hello, how are you?"
python client.py "Bonjour" --source fr
python client.py "Good morning" --json
echo Thank you | python client.py
```

`chcp 65001` permet d'afficher l'arabe dans la console (le client écrit en UTF-8).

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

## Client PHP

Dossier `clients/php/` : une page web (`index.php`) avec un formulaire. Elle appelle l'API avec l'authentification Basic
(`TranslatorClient.php`), puis affiche la traduction en arabe, de droite à gauche. Aucune dépendance Composer.

### Installer PHP

```bat
winget install PHP.PHP.8.4
```

winget n'ajoute pas toujours PHP au `PATH`. Dans ce cas, ajoutez-le pour la session cmd en cours :

```bat
set PATH=%LOCALAPPDATA%\Microsoft\WinGet\Packages\PHP.PHP.8.4_Microsoft.Winget.Source_8wekyb3d8bbwe;%PATH%
php -v
php -m
```

(Si le nom du dossier diffère, cherchez-le avec `dir "%LOCALAPPDATA%\Microsoft\WinGet\Packages" | findstr PHP`.)
PHP 8.1 ou plus récent est requis. Modules nécessaires, tous présents dans une installation standard sans `php.ini` :
`standard`, `json`, `pcre`, avec `allow_url_fopen = On` (valeur par défaut).

### Configuration

```bat
cd clients\php
copy config.example.php config.php
```

Renseignez `base_url`, `username` et `password` dans `config.php`. Ce fichier est **ignoré par git** ; seul
`config.example.php` est versionné. Chaque valeur peut aussi venir d'une variable d'environnement (`TRANSLATOR_URL`,
`TRANSLATOR_USERNAME`, `TRANSLATOR_PASSWORD`), ce qui évite d'écrire le mot de passe dans un fichier : dans ce cas,
laissez `config.php` tel quel et définissez les variables avant de lancer PHP :

```bat
set TRANSLATOR_USERNAME=alice
set TRANSLATOR_PASSWORD=monMotDePasse
```

### Lancement

```bat
cd clients\php
php -S localhost:8000
```

Ouvrez http://localhost:8000, saisissez « Good morning » et cliquez sur Traduire : la page affiche `صباح الخير`
(mode mock). Les erreurs s'affichent avec un message clair :

| Cas | Message |
|---|---|
| serveur arrêté ou mauvaise `base_url` | « Impossible de joindre le serveur … » |
| mauvais mot de passe (401) | « Authentification refusée (401) … » |
| rôle manquant (403), quota (429), erreur du LLM (502/503) | message dédié, avec le détail renvoyé par le serveur |
| texte vide, trop long ou non UTF-8 | message de validation, sans appel au serveur |
| `config.php` absent | « Fichier config.php introuvable … » |

Tout le texte affiché est échappé (`htmlspecialchars`).

### Transport HTTP : flux PHP natifs, sans extension

Par défaut, `TranslatorClient` utilise les **flux PHP natifs** : `file_get_contents()` avec un contexte
`stream_context_create()` (méthode `POST`, en-tête `Authorization: Basic …`, `Content-Type: application/json`,
`ignore_errors` à `true` pour lire le corps JSON des réponses 4xx/5xx, délai maximum). Ces fonctions font partie du
cœur de PHP : **aucune extension à activer** pour appeler le serveur en `http://`. Une URL en `https://` demanderait
en plus l'extension `openssl`.

cURL reste possible avec `'transport' => 'curl'` dans `config.php`, mais n'est utilisé que si l'extension `curl` est
chargée ; sinon le client revient automatiquement aux flux natifs. Sur certains postes Windows, une stratégie de
contrôle des applications bloque le chargement de `php_curl.dll` : avec les flux natifs, ce blocage n'a aucune
conséquence. La page affiche le transport utilisé sous la traduction.

## Application mobile (React Native / Expo)

Application Expo (SDK 58, JavaScript) dans `mobile/`, testée sur iPhone avec **Expo Go**.

### Fonctionnalités

- **Écran Traduire** : saisie du texte (compteur /2000), bouton Traduire, indicateur de chargement, résultat en
  arabe affiché de droite à gauche (`writingDirection: 'rtl'`), sélectionnable, bouton **Copier**
  (`expo-clipboard`), modèle / durée / cache ; erreurs claires avec raccourci « Ouvrir les réglages » quand il faut
  corriger l'URL ou les identifiants.
- **Écran Réglages** : URL du serveur, utilisateur, mot de passe, stockés chiffrés avec **`expo-secure-store`**
  (Keystore Android / Keychain iOS) ; bouton « Tester la connexion » (`GET /api/health` puis une petite traduction).
- **Lecture à voix haute** : bouton « Écouter » / « Arrêter » sous la traduction (**`expo-speech`**, synthèse vocale
  du système : AVSpeechSynthesizer sur iPhone). La voix utilisée s'affiche (ex. « voix ar-SA »).
- Appels asynchrones avec `fetch` + authentification **Basic** (encodage UTF-8), délai max 35 s (`AbortController`).

### Fichiers

| Fichier | Rôle |
|---|---|
| `App.js` | navigation (React Navigation, native stack) |
| `src/screens/TranslateScreen.js` | écran principal |
| `src/screens/SettingsScreen.js` | réglages |
| `src/api.js` | client HTTP (`translate`, `checkConnection`, messages d'erreur) |
| `src/settings.js` | lecture / écriture dans `expo-secure-store` |
| `src/url.js` | validation de l'URL (refuse `localhost`) |
| `src/config.js` | URL par défaut |
| `src/speech.js` | lecture à voix haute (`expo-speech`, choix de la voix arabe) |
| `__tests__/speech.test.js` | tests Jest de la lecture (`expo-speech` simulé) |
| `__tests__/api.test.js` | tests Jest (`fetch` simulé, aucun appel réseau) |

### Le téléphone doit joindre le PC

- **Pas de `localhost`** : sur le téléphone, `localhost` désigne le téléphone. L'URL doit contenir l'**adresse IP du
  PC sur le Wi-Fi** : `ipconfig`, carte « Wi-Fi », ligne « Adresse IPv4 » (ignorer les cartes VMware/VirtualBox).
- **URL par défaut** : `extra.defaultServerUrl` dans `mobile/app.json` contient l'IP du poste de développement
  d'origine (`http://100.103.113.171:9080`), qui ne correspond pas à votre PC. Trois façons de la remplacer, au
  choix : la saisir dans l'écran **Réglages** de l'app (prioritaire, conservée sur le téléphone) ; définir
  `set EXPO_PUBLIC_SERVER_URL=http://<IP du PC>:9080` avant `npx expo start` ; ou modifier `app.json`.
- **Serveur sur toutes les interfaces** : `server.xml` déclare `<httpEndpoint host="*">`, Liberty écoute donc sur
  `0.0.0.0:9080` (vérifier : `netstat -ano | findstr :9080`). Rien à changer.
- **Pare-feu Windows** : il faut une règle entrante pour `java.exe` (port 9080) et `node.exe` (Metro, port 8081).
  Windows la propose au premier lancement ; sinon, dans un **cmd administrateur** :

  ```bat
  netsh advfirewall firewall add rule name="Darija Translator 9080" dir=in action=allow protocol=TCP localport=9080 profile=any
  netsh advfirewall firewall add rule name="Expo Metro 8081" dir=in action=allow protocol=TCP localport=8081 profile=any
  ```
- **Test réseau** : dans le navigateur du téléphone, ouvrir `http://<IP du PC>:9080/api/health` → doit afficher
  `{"status":"UP",...}`. Sinon l'app ne pourra pas non plus joindre le serveur (voir
  [Wi-Fi de campus](#limites-connues)).

### Lancer (cmd)

Le serveur Java doit tourner (voir [Démarrage rapide](#démarrage-rapide-mode-mock)).

```bat
cd mobile
npm install
set REACT_NATIVE_PACKAGER_HOSTNAME=<IP du PC>
set EXPO_PUBLIC_SERVER_URL=http://<IP du PC>:9080
npx expo start
```

`REACT_NATIVE_PACKAGER_HOSTNAME` force l'IP annoncée dans le QR code (sans elle, Expo peut choisir l'IP d'une carte
VMware injoignable depuis le téléphone).

### Ouvrir dans Expo Go sur iPhone

1. Installer **Expo Go** depuis l'App Store, en version compatible SDK 58.
2. Téléphone et PC sur le même réseau.
3. Scanner le QR code affiché par `npx expo start` avec l'**appareil photo** de l'iPhone, puis toucher la bannière
   « Ouvrir dans Expo Go ». À défaut, saisir l'URL `exp://<IP du PC>:8081` dans Expo Go.
   (Android : « Scan QR code » dans Expo Go.)
4. Dans l'app : **Réglages** → vérifier l'URL, saisir l'utilisateur (ex. `alice`) et le mot de passe →
   « Tester la connexion » → **Enregistrer**. Revenir, saisir « Good morning » → **Traduire** → **Écouter**.

Dans le terminal Expo : `r` recharge l'app, `j` ouvre le débogueur. Pour une capture d'écran sur iPhone : bouton
latéral + bouton volume haut.

### HTTP non chiffré (développement)

Le service est en `http://` pendant le développement. **Expo Go** autorise déjà le trafic en clair. Pour un build
natif (`npx expo run:android`, EAS), `mobile/app.json` active `android.usesCleartextTraffic` via le plugin
`expo-build-properties`, et `NSAllowsArbitraryLoads` côté iOS. Ces réglages sont **réservés au développement** :
en production, le service doit être en HTTPS (le mot de passe Basic circule sinon en clair) et ces options retirées.

## Lecture à voix haute et traduction vocale

| Client | Lecture de la traduction | Dictée du texte source |
|---|---|---|
| Extension Chrome | `speechSynthesis` (bouton « Écouter ») | Web Speech API (`webkitSpeechRecognition`, bouton « Dicter ») |
| App mobile | `expo-speech` (bouton « Écouter ») | — (le clavier iOS propose déjà la dictée) |

### Choix de la voix : pas de voix darija

Les moteurs de synthèse vocale (Windows, Chrome, iOS, Android) ne proposent en général **aucune voix darija**. Les deux
clients choisissent donc la voix **arabe** la plus proche disponible sur l'appareil :

1. `ar-MA` (arabe du Maroc) si elle existe ;
2. sinon `ar-SA` (arabe d'Arabie saoudite, c'est-à-dire de l'arabe standard) ;
3. sinon n'importe quelle autre voix `ar-*` ; à langue égale, une voix locale ou « améliorée » est préférée.

Si aucune voix arabe n'est installée, un message l'indique :

- **Windows / Chrome** : Paramètres → Heure et langue → Voix (ou Langue et région) → ajouter une voix **Arabe**, puis
  redémarrer Chrome. Chrome peut aussi proposer des voix en ligne.
- **iPhone** : une voix `ar-SA` (Majed) est fournie avec iOS ; une version « améliorée » se télécharge dans
  Réglages → Accessibilité → Contenu énoncé → Voix → Arabe. Si l'iPhone est en **mode silencieux** (bouton latéral),
  la lecture peut être muette : désactivez-le et montez le volume.

### Reconnaissance vocale (extension)

- La langue de la dictée suit le menu de langue source (anglais → `en-US`, français → `fr-FR`, espagnol → `es-ES`,
  arabe → `ar-MA`, allemand → `de-DE`, détection auto → `en-US`).
- Dans Chrome, l'audio est envoyé aux serveurs de Google pour être transcrit : il faut une connexion Internet.
- Le micro doit être autorisé une fois pour l'extension (voir
  [Autorisation du micro](#autorisation-du-micro-dans-une-extension)).

## Sécurité

### Authentification Basic : HTTPS obligatoire en production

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

### Utilisateurs et rôles

- Les mots de passe ne sont **jamais stockés en clair** : seulement un hash PBKDF2-HMAC-SHA512
  (210 000 itérations, sel aléatoire), vérifié en temps constant. Un utilisateur inconnu prend autant de temps
  qu'un mauvais mot de passe : le temps de réponse ne révèle pas quels noms existent.
- Utilisateur principal : `TRANSLATOR_USER` + `TRANSLATOR_PASSWORD_HASH` (rôle `translator`).
- Utilisateurs supplémentaires (facultatif) : `TRANSLATOR_USERS_FILE` pointe vers un fichier properties
  (modèle : `backend/config/users.properties.example` ; le vrai `users.properties` est ignoré par git). Générez
  chaque hash avec `PasswordHasher` comme dans le [démarrage rapide](#démarrage-rapide-mode-mock) :

  ```properties
  alice.password=PBKDF2WithHmacSHA512:210000:...
  alice.roles=translator
  bob.password=PBKDF2WithHmacSHA512:210000:...
  bob.roles=
  ```

  ```bat
  set TRANSLATOR_USERS_FILE=C:\chemin\vers\users.properties
  ```

  `bob` est authentifié mais n'a pas le rôle : il reçoit 403 sur `/api/translate`.
- `/api/translate` est protégé par `@RolesAllowed("translator")` et par une contrainte de sécurité dans `web.xml`.
  Sans identifiants valides, la réponse est 401 avec `WWW-Authenticate` ; sans le rôle, 403.

### CORS

`CorsFilter` autorise les origines de `CORS_ALLOWED_ORIGINS` (par défaut l'extension Chrome
`chrome-extension://*` et les clients web locaux `http://localhost:*` et `http://127.0.0.1:*`, dont Expo web).
L'application mobile native n'envoie pas d'en-tête `Origin` et n'est pas concernée par le CORS.
Les requêtes OPTIONS de pré-vérification répondent 204 avec `Access-Control-Allow-Headers: Authorization, Content-Type`,
sans authentification. Les réponses 401/403 portent aussi les en-têtes CORS, pour que le navigateur puisse les lire.

### Secrets et dépôt git

- La clé Groq n'est lue que depuis la variable d'environnement `GROQ_API_KEY` ; elle n'est jamais écrite dans le
  code, `translator.properties`, `server.xml` ni un fichier versionné, et n'apparaît dans aucun log ni message
  d'erreur. Le serveur l'envoie à Groq dans l'en-tête `Authorization: Bearer …`, jamais dans l'URL.
- De même, la clé Gemini (option) n'est lue que depuis `GEMINI_API_KEY` et part dans l'en-tête `x-goog-api-key`.
- Le projet n'utilise pas de fichier `server.env` pour les clés ; par précaution, `server.env` est ignoré par git
  (Liberty en génère un dans `target/`, lui aussi ignoré).
- Ignorés par git : `.env`, `.env.*` (sauf `.env.example`), `server.env`, `users.properties`, `clients/php/config.php`.
  Seuls des modèles sans valeur réelle sont versionnés (`.env.example`, `users.properties.example`,
  `config.example.php`, collection Postman sans mot de passe).
- Côté clients, les identifiants restent sur l'appareil : `chrome.storage.local` (extension, non chiffré),
  `expo-secure-store` (mobile, chiffré), variables d'environnement ou `config.php` (PHP, Python).

## Limites connues

- **Qualité de la darija** : la darija n'a pas d'orthographe standard et le LLM en voit peu d'exemples. Le
  modèle (Groq `openai/gpt-oss-120b` ou Gemini) produit en général une darija compréhensible, mais il glisse parfois vers l'arabe standard (fusha), mélange les
  registres ou choisit une graphie différente pour un même mot (`لاگار` / `لاكار`). Le prompt impose l'alphabet arabe
  et la darija du quotidien, mais une relecture humaine reste utile. En mode mock, seules 10 phrases sont
  « traduites » ; les autres textes sont renvoyés avec le préfixe `[mock]`.
- **Voix arabe** : aucune voix darija n'existe dans les moteurs de synthèse vocale. La lecture utilise une voix
  arabe (de préférence `ar-MA`, en pratique souvent `ar-SA`, faite pour l'arabe standard) : la prononciation des
  mots propres à la darija (`بزاف`, `كيداير`…), des emprunts au français et de la lettre `گ` est approximative, sans
  accent marocain. Sur un PC sans voix arabe installée, il n'y a pas de lecture.
- **Quotas gratuits** : Groq limite chaque modèle par minute et par jour (requêtes et jetons, voir
  [Quota gratuit de Groq](#quota-gratuit-de-groq)) ; Gemini est bien plus restrictif (20 requêtes par jour pour
  `gemini-3.8-flash` au 01/12/2026). Au-delà, le service renvoie 429 jusqu'à la remise à zéro du quota. Les modèles
  gratuits et leurs quotas changent souvent : le modèle se règle avec `GROQ_MODEL` (ou `GEMINI_MODEL`). Le cache et le
  mode mock limitent la consommation.
- **Modèle qui raisonne** : `gpt-oss-120b` produit des jetons de raisonnement avant la réponse ; ils comptent dans le
  quota de jetons et dans `GROQ_MAX_TOKENS`. `reasoning_effort: "low"` les limite.
- **Wi-Fi de campus** : les réseaux d'école ou d'université isolent souvent les appareils entre eux. Le téléphone
  ne peut alors pas joindre le PC (le test `http://<IP du PC>:9080/api/health` échoue). Solution : activer le
  **partage de connexion** du téléphone, y connecter le PC, reprendre la nouvelle IP (`ipconfig`) dans les Réglages
  de l'app et relancer `npx expo start`. `npx expo start --tunnel` ne tunnelise que Metro, pas le serveur Java.
  Certains réseaux bloquent aussi la reconnaissance vocale de Chrome ou l'accès aux API Groq et Gemini.
- **Cache en mémoire** : il est perdu au redémarrage et n'est pas partagé entre plusieurs instances du serveur.
- **HTTP en développement** : sans HTTPS, le mot de passe Basic circule en clair sur le réseau (voir
  [Sécurité](#sécurité)).

## Tests

Aucun test n'appelle Groq ni Gemini.

| Partie | Commande (cmd) | Contenu |
|---|---|---|
| Backend, tests unitaires | `cd backend` puis `mvn test` | 116 tests : service, cache, mock, client Groq contre un serveur HTTP simulé, client Gemini avec faux transport HTTP, choix du fournisseur, sécurité, CORS, mapping des erreurs |
| Backend, intégration | voir ci-dessous | 10 tests `SecurityIT` contre un serveur lancé en mode mock (200, 401, 403, 400, CORS) |
| Client Python | `cd clients\python` puis `python -m pytest` (venv activé) | 28 tests avec une fausse `requests.Session`, aucun appel réseau |
| Application mobile | `cd mobile` puis `npm test` | 35 tests Jest (`fetch` et `expo-speech` simulés) |
| Extension Chrome | dans Chrome | `lib/speech.js` vérifié avec Node ; lecture, dictée et menu contextuel testés à la main |

Pour les tests unitaires du backend, Maven force `GROQ_API_KEY` et `GEMINI_API_KEY` vides et `LLM_PROVIDER=mock`.

`GroqClientTest` démarre un **serveur HTTP simulé** (`com.sun.net.httpserver.HttpServer` du JDK, sur `127.0.0.1`,
port libre) et y pointe `GROQ_BASE_URL`, avec une fausse clé. Il vérifie la requête envoyée (chemin
`/openai/v1/chat/completions`, `Authorization: Bearer`, modèle, messages `system`/`user`, `reasoning_effort`,
`temperature`, `max_completion_tokens`) et chaque cas d'erreur : succès, 401, 429 avec `Retry-After` (sans nouvelle
tentative), 500, 503 retenté une seule fois, délai dépassé, réponse vide, sans choix, `content` nul, JSON invalide,
serveur injoignable, clé absente (aucune requête envoyée).

Tests d'intégration : le serveur doit tourner **en mode mock**, avec un utilisateur qui a le rôle et un utilisateur
sans rôle (voir [Utilisateurs et rôles](#utilisateurs-et-rôles)) :

```bat
cd backend
mvn test-compile failsafe:integration-test failsafe:verify -Dit.user=alice -Dit.password=... -Dit.noRoleUser=bob -Dit.noRolePassword=...
```

(`-Dit.baseUrl=http://hote:port` si le serveur n'est pas sur `http://localhost:9080`.)

## Structure du dépôt

```
backend/            service REST Jakarta (Maven, Open Liberty)
  src/main/java/ma/darija/translator/
    rest/           TranslatorResource, HealthResource, DTO
    service/        TranslationService, TranslationCache
    llm/            LlmClient, GroqClient, GeminiClient, MockLlmClient, LlmClientProducer
    security/       SecurityConfig, TranslatorIdentityStore, UserRepository, PasswordHasher, CORS
    config/         TranslatorConfig (variables d'environnement + translator.properties)
    error/          exceptions et TranslatorExceptionMapper
  src/main/liberty/config/server.xml
  config/users.properties.example
chrome-extension/   extension Chrome Manifest V3
clients/php/        client PHP (page web)
clients/python/     client Python (bibliothèque + CLI)
mobile/             application React Native (Expo)
docs/uml/           diagrammes UML (PlantUML + PNG)
docs/screenshots/   captures d'écran
docs/postman/       collection Postman
.env.example        liste des variables d'environnement (aide-mémoire, sans valeur réelle)
```
