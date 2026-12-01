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
