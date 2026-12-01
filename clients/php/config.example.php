<?php
// Copiez ce fichier en config.php (non versionné) et renseignez vos identifiants.
// Chaque valeur peut aussi venir d'une variable d'environnement (TRANSLATOR_URL, TRANSLATOR_USERNAME,
// TRANSLATOR_PASSWORD), ce qui évite d'écrire le mot de passe dans un fichier.
return [
    'base_url' => getenv('TRANSLATOR_URL') ?: 'http://localhost:9080',
    'username' => getenv('TRANSLATOR_USERNAME') ?: 'alice',
    'password' => getenv('TRANSLATOR_PASSWORD') ?: 'votre-mot-de-passe',
    // 'stream' (défaut) : flux PHP natifs, aucune extension requise pour http://.
    // 'curl' : utilisé seulement si l'extension curl est chargée, sinon retour automatique aux flux.
    'transport' => 'stream',
];
