# CLAUDE.md — Darija Translator (Mini Project 2 : LLM-powered RESTful Web Service)

Cours du Pr. Nfaoui. Répondre **en français**. Environnement **Windows**, donner les commandes pour **cmd**.

## Énoncé
Web service REST Java qui traduit un texte (anglais par défaut) en **darija** (arabe dialectal
marocain) à l'aide d'un LLM (**Google Gemini**, offre gratuite), accompagné de plusieurs clients.

### Exigences
- Service REST avec **Jakarta RESTful Web Services** : ressource `TranslatorResource`,
  méthode métier `translate()` qui reçoit le texte et renvoie sa traduction.
- Sécurisé avec **Jakarta Authentication / Jakarta Security**, authentification **Basic**.
- Projet **Maven** ; serveur **Open Liberty** (features `restfulWS-3.1`, `appSecurity-5.0`, `cdi-4.0`),
  lancé avec `mvn liberty:dev` ; jar exécutable possible (conteneur embarqué).
- Clients :
  - extension Chrome **Manifest V3** : `chrome.sidePanel`, menu clic droit, texte sélectionné copié automatiquement ;
  - client **PHP** ;
  - client **Python** ;
  - application mobile **React Native** (Expo).
- Extensions : lecture à voix haute (text-to-speech), traduction vocale. (LLM local non retenu : Gemini uniquement.)
- Livrables : diagrammes UML (classes, déploiement, séquence), README, dépôt GitHub.

## Structure du dépôt
```
backend/            service REST Jakarta (Maven, Open Liberty)
chrome-extension/   extension Chrome MV3
clients/php/        client PHP
clients/python/     client Python
mobile/             app React Native (Expo)
docs/uml/           diagrammes UML (PlantUML)
```

## Étapes prévues
0. Initialisation du monorepo (structure, CLAUDE.md, .gitignore, hook git) — fait
1. Backend : `TranslatorResource.translate()` + appel à l'API Gemini — fait
2. Sécurité : authentification Basic (Jakarta Security) + CORS — fait
   2b. Économie du quota Gemini : fournisseur `mock` (LLM_PROVIDER), cache, une seule nouvelle tentative sur 503 — fait
3. Extension Chrome MV3 (side panel, menu contextuel) — fait
4. Clients PHP et Python — fait
5. Application mobile React Native (Expo SDK 58, Expo Go) — fait
6. Extensions : text-to-speech (extension + mobile), traduction vocale (extension), isolation bidi du mock — fait
   (LLM local abandonné : le LLM du projet reste Gemini, pas d'OllamaClient)
7. Diagrammes UML (PlantUML → PNG dans docs/uml) + README final — fait
8. README complet (captures, limites, jar exécutable), test en clone vierge, tous les tests, contrôle des secrets, push GitHub — fait

## Conventions
- **Commits** : aucune mention de Claude, **pas** de ligne `Co-Authored-By`, **pas** de ligne
  `Claude-Session`. Le hook local `.git/hooks/commit-msg` refuse ces lignes.
- **Clé Gemini** : lue uniquement depuis la variable d'environnement `GEMINI_API_KEY`.
  Jamais dans le code, jamais dans git. `.env` est ignoré ; seul `.env.example` (sans vraie clé) est versionné.
- **Quota Gemini (20 requêtes/jour en gratuit)** : pendant le développement des clients et des extensions
  (extension Chrome, PHP, Python, mobile, TTS, UML…), le serveur tourne avec **`LLM_PROVIDER=mock`**
  (`set LLM_PROVIDER=mock` avant `mvn liberty:dev`). Gemini n'est utilisé que pour une vérification finale ponctuelle.
- **Tests unitaires** : ils n'appellent **jamais** Gemini (faux `LlmClient`, faux transport HTTP ; surefire force
  `GEMINI_API_KEY` vide et `LLM_PROVIDER=mock`). Les tests d'intégration tournent contre un serveur en mode mock.
- **Modèle Gemini configurable** via `GEMINI_MODEL` (le modèle gratuit change souvent) :
  valeur par défaut dans la configuration, jamais codée en dur dans la logique.
- Identifiants Basic du service : `TRANSLATOR_USER` / `TRANSLATOR_PASSWORD_HASH` (hash PBKDF2, jamais de mot de passe
  en clair) ; utilisateurs supplémentaires via `TRANSLATOR_USERS_FILE` (fichier non versionné).
