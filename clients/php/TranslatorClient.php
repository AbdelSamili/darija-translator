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

/**
 * Client du service REST Darija Translator (POST /api/translate, authentification Basic).
 *
 * Transport HTTP :
 *  - par défaut, les flux PHP natifs (file_get_contents + stream_context_create) : aucune extension requise
 *    pour un serveur en http:// (https:// demanderait l'extension openssl) ;
 *  - cURL seulement si on le demande ('transport' => 'curl') ET que l'extension est chargée ; sinon retour aux flux.
 */
final class TranslatorClient
{
    public const MAX_LENGTH = 2000;

    private readonly string $transport;

    public function __construct(
        private readonly string $baseUrl,
        private readonly string $username,
        private readonly string $password,
        private readonly int $timeoutSeconds = 35,
        string $transport = 'stream',
    ) {
        if ($username === '' || $password === '') {
            throw new TranslatorException("Identifiants manquants : renseignez 'username' et 'password' dans config.php.");
        }
        $this->transport = ($transport === 'curl' && function_exists('curl_init')) ? 'curl' : 'stream';
    }

    /** Transport réellement utilisé : 'stream' ou 'curl'. */
    public function transport(): string
    {
        return $this->transport;
    }

    /** @return array{translation: string, model: string, durationMs: int, cached: bool} */
    public function translate(string $text, ?string $sourceLanguage = null): array
    {
        $text = trim($text);
        if ($text === '') {
            throw new TranslatorException('Le texte à traduire est vide.');
        }
        if (preg_match('//u', $text) !== 1) {
            throw new TranslatorException("Le texte n'est pas encodé en UTF-8.");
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
        $json = json_encode($payload, JSON_UNESCAPED_UNICODE | JSON_THROW_ON_ERROR);
        [$status, $raw] = $this->transport === 'curl' ? $this->postWithCurl($url, $json) : $this->postWithStream($url, $json);

        $body = json_decode($raw, true);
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

    /** @return array{0: int, 1: string} code HTTP et corps */
    private function postWithStream(string $url, string $json): array
    {
        if (str_starts_with(strtolower($url), 'https://') && !extension_loaded('openssl')) {
            throw new TranslatorException("Une URL https:// nécessite l'extension PHP openssl (extension=openssl dans php.ini).");
        }
        $context = stream_context_create([
            'http' => [
                'method' => 'POST',
                'header' => implode("\r\n", [
                    'Authorization: Basic ' . base64_encode($this->username . ':' . $this->password),
                    'Content-Type: application/json',
                    'Accept: application/json',
                    'Connection: close',
                ]),
                'content' => $json,
                'timeout' => (float) $this->timeoutSeconds,
                'ignore_errors' => true,   // lire aussi le corps JSON des réponses 4xx/5xx
                'follow_location' => 0,
            ],
        ]);

        $warning = '';
        set_error_handler(static function (int $no, string $message) use (&$warning): bool {
            $warning = $message;
            return true;
        });
        try {
            $raw = file_get_contents($url, false, $context);
        } finally {
            restore_error_handler();
        }

        $headers = function_exists('http_get_last_response_headers')
            ? (http_get_last_response_headers() ?? [])
            : ($http_response_header ?? []);
        if ($raw === false || $headers === []) {
            if (stripos($warning, 'timed out') !== false) {
                throw $this->timeoutError();
            }
            throw $this->unreachableError();
        }
        return [self::statusFromHeaders($headers), $raw];
    }

    /** @return array{0: int, 1: string} code HTTP et corps */
    private function postWithCurl(string $url, string $json): array
    {
        $ch = curl_init($url);
        curl_setopt_array($ch, [
            CURLOPT_POST => true,
            CURLOPT_POSTFIELDS => $json,
            CURLOPT_HTTPHEADER => ['Content-Type: application/json', 'Accept: application/json'],
            CURLOPT_HTTPAUTH => CURLAUTH_BASIC,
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
            throw $errno === CURLE_OPERATION_TIMEDOUT ? $this->timeoutError() : $this->unreachableError();
        }
        return [$status, (string) $raw];
    }

    /** Code HTTP de la dernière ligne de statut (la dernière, au cas où il y aurait eu une réponse intermédiaire). */
    private static function statusFromHeaders(array $headers): int
    {
        $status = 0;
        foreach ($headers as $line) {
            if (preg_match('#^HTTP/\S+\s+(\d{3})#', $line, $m)) {
                $status = (int) $m[1];
            }
        }
        return $status;
    }

    private function unreachableError(): TranslatorException
    {
        return new TranslatorException(
            "Impossible de joindre le serveur {$this->baseUrl}. Vérifiez qu'il est démarré (mvn liberty:dev) et que 'base_url' est correcte."
        );
    }

    private function timeoutError(): TranslatorException
    {
        return new TranslatorException("Le serveur {$this->baseUrl} n'a pas répondu dans les {$this->timeoutSeconds} s.");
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
