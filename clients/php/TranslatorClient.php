<?php
declare(strict_types=1);

/** Erreur du client : le message est affichable tel quel. */
final class TranslatorException extends RuntimeException
{
    public function __construct(string $message, public readonly int $httpStatus = 0, public readonly string $errorCode = '')
    {
        parent::__construct($message);
    }
}

/** Client du service REST Darija Translator (POST /api/translate, authentification Basic) via cURL. */
final class TranslatorClient
{
    public const MAX_LENGTH = 2000;

    public function __construct(
        private readonly string $baseUrl,
        private readonly string $username,
        private readonly string $password,
        private readonly int $timeoutSeconds = 35,
    ) {
        if ($username === '' || $password === '') {
            throw new TranslatorException("Identifiants manquants : renseignez 'username' et 'password' dans config.php.");
        }
    }

    /** @return array{translation: string, model: string, durationMs: int, cached: bool} */
    public function translate(string $text, ?string $sourceLanguage = null): array
    {
        if (!function_exists('curl_init')) {
            throw new TranslatorException("L'extension PHP cURL n'est pas activée : ajoutez « extension=curl » dans php.ini.");
        }
        $text = trim($text);
        if ($text === '') {
            throw new TranslatorException('Le texte à traduire est vide.');
        }
        $length = preg_match_all('/./us', $text); // nombre de caractères UTF-8, sans mbstring
        if ($length > self::MAX_LENGTH) {
            throw new TranslatorException(sprintf('Le texte dépasse %d caractères (%d).', self::MAX_LENGTH, $length));
        }

        $payload = ['text' => $text];
        if ($sourceLanguage !== null && $sourceLanguage !== '') {
            $payload['sourceLanguage'] = $sourceLanguage;
        }

        $url = rtrim($this->baseUrl, '/') . '/api/translate';
        $ch = curl_init($url);
        curl_setopt_array($ch, [
            CURLOPT_POST => true,
            CURLOPT_POSTFIELDS => json_encode($payload, JSON_UNESCAPED_UNICODE),
            CURLOPT_HTTPHEADER => ['Content-Type: application/json', 'Accept: application/json'],
            CURLOPT_HTTPAUTH => CURLAUTH_BASIC,          // en-tête Authorization: Basic base64(user:mdp)
            CURLOPT_USERPWD => $this->username . ':' . $this->password,
            CURLOPT_RETURNTRANSFER => true,
            CURLOPT_CONNECTTIMEOUT => 5,
            CURLOPT_TIMEOUT => $this->timeoutSeconds,
        ]);
        $raw = curl_exec($ch);
        $status = (int) curl_getinfo($ch, CURLINFO_RESPONSE_CODE);
        $errno = curl_errno($ch);
        curl_close($ch);

        if ($raw === false || $errno !== 0) {
            if ($errno === CURLE_OPERATION_TIMEDOUT) {
                throw new TranslatorException("Le serveur {$this->baseUrl} n'a pas répondu dans les {$this->timeoutSeconds} s.");
            }
            throw new TranslatorException(
                "Impossible de joindre le serveur {$this->baseUrl}. Vérifiez qu'il est démarré (mvn liberty:dev) et que 'base_url' est correcte."
            );
        }

        $body = json_decode((string) $raw, true);
        if ($status !== 200) {
            throw self::errorFromResponse($status, is_array($body) ? $body : []);
        }
        if (!is_array($body) || !isset($body['translation'])) {
            throw new TranslatorException('Réponse inattendue du serveur (JSON sans champ « translation »).');
        }
        return [
            'translation' => (string) $body['translation'],
            'model' => (string) ($body['model'] ?? ''),
            'durationMs' => (int) ($body['durationMs'] ?? 0),
            'cached' => (bool) ($body['cached'] ?? false),
        ];
    }

    private static function errorFromResponse(int $status, array $body): TranslatorException
    {
        $code = (string) ($body['error'] ?? '');
        $detail = isset($body['message']) ? ' Détail du serveur : ' . $body['message'] : '';
        $message = match ($status) {
            400 => 'Requête refusée par le serveur.' . $detail,
            401 => 'Authentification refusée (401) : utilisateur ou mot de passe incorrect dans config.php.',
            403 => "Accès refusé (403) : cet utilisateur n'a pas le rôle « translator ».",
            429 => 'Quota du modèle de traduction épuisé (429). Réessayez plus tard.' . $detail,
            502 => 'Le modèle de traduction a renvoyé une erreur (502). Réessayez.' . $detail,
            503 => "Le modèle de traduction n'est pas disponible sur le serveur (503)." . $detail,
            default => "Erreur du serveur (HTTP $status)." . $detail,
        };
        return new TranslatorException($message, $status, $code);
    }
}
