<?php
declare(strict_types=1);

require __DIR__ . '/TranslatorClient.php';

function e(string $value): string
{
    return htmlspecialchars($value, ENT_QUOTES | ENT_SUBSTITUTE, 'UTF-8');
}

$languages = ['' => 'Détection auto', 'en' => 'Anglais', 'fr' => 'Français', 'es' => 'Espagnol', 'de' => 'Allemand'];

$text = '';
$source = 'en';
$result = null;
$error = null;

$configFile = __DIR__ . '/config.php';
$config = is_file($configFile) ? require $configFile : null;
if (!is_array($config)) {
    $error = 'Fichier config.php introuvable : copiez config.example.php en config.php et renseignez vos identifiants.';
}

if ($_SERVER['REQUEST_METHOD'] === 'POST') {
    $text = (string) ($_POST['text'] ?? '');
    $source = (string) ($_POST['source'] ?? '');
    if (!array_key_exists($source, $languages)) {
        $source = '';
    }
    if ($error === null) {
        try {
            $client = new TranslatorClient(
                (string) ($config['base_url'] ?? 'http://localhost:9080'),
                (string) ($config['username'] ?? ''),
                (string) ($config['password'] ?? ''),
                35,
                (string) ($config['transport'] ?? 'stream'),
            );
            $result = $client->translate($text, $source);
        } catch (TranslatorException $ex) {
            $error = $ex->getMessage();
        }
    }
}
?>
<!doctype html>
<html lang="fr">
<head>
  <meta charset="utf-8">
  <meta name="viewport" content="width=device-width, initial-scale=1">
  <title>Darija Translator — client PHP</title>
  <style>
    :root {
      color-scheme: light dark;
      --bg: #f7f7f5; --surface: #fff; --border: #dcdcd7; --text: #1c1c1a; --muted: #6b6b66;
      --accent: #0f766e; --accent-hover: #0b5f58; --accent-text: #fff;
      --error-bg: #fdecec; --error-border: #f3b8b8; --error-text: #8a1c1c;
    }
    @media (prefers-color-scheme: dark) {
      :root {
        --bg: #161716; --surface: #1f2120; --border: #363936; --text: #ececea; --muted: #9b9e99;
        --accent: #2bb3a4; --accent-hover: #4cc7b9; --accent-text: #0b1f1d;
        --error-bg: #3a1d1d; --error-border: #6b2f2f; --error-text: #f5c2c2;
      }
    }
    * { box-sizing: border-box; }
    body { margin: 0; padding: 32px 16px; background: var(--bg); color: var(--text);
           font: 15px/1.5 "Segoe UI", system-ui, -apple-system, Roboto, sans-serif; }
    main { max-width: 640px; margin: 0 auto; background: var(--surface); border: 1px solid var(--border);
           border-radius: 12px; padding: 24px; }
    h1 { font-size: 20px; margin: 0 0 4px; }
    .intro { color: var(--muted); margin: 0 0 20px; }
    .head { display: flex; justify-content: space-between; align-items: center; margin-bottom: 6px; }
    label { font-size: 13px; font-weight: 600; color: var(--muted); }
    textarea, select { font: inherit; color: var(--text); background: var(--surface);
                       border: 1px solid var(--border); border-radius: 8px; padding: 8px 10px; }
    textarea { width: 100%; resize: vertical; }
    select { padding: 4px 8px; font-size: 13px; }
    button { margin-top: 12px; width: 100%; font: inherit; font-weight: 600; padding: 10px; border: 0;
             border-radius: 8px; background: var(--accent); color: var(--accent-text); cursor: pointer; }
    button:hover { background: var(--accent-hover); }
    :focus-visible { outline: 2px solid #14b8a6; outline-offset: 1px; }
    .error { margin-top: 16px; padding: 10px 12px; border: 1px solid var(--error-border); border-radius: 8px;
             background: var(--error-bg); color: var(--error-text); }
    .result-block { margin-top: 20px; }
    .result { padding: 12px 14px; border: 1px solid var(--border); border-radius: 8px; white-space: pre-wrap;
              font-family: "Noto Naskh Arabic", "Segoe UI", Tahoma, Arial, sans-serif; font-size: 1.5rem; line-height: 1.9; }
    .meta { margin-top: 6px; font-size: 12px; color: var(--muted); }
  </style>
</head>
<body>
<main>
  <h1>Darija Translator</h1>
  <p class="intro">Client PHP : traduit un texte en darija marocaine via le service REST.</p>

  <form method="post">
    <div class="head">
      <label for="text">Texte à traduire</label>
      <select name="source" aria-label="Langue du texte">
        <?php foreach ($languages as $code => $label): ?>
          <option value="<?= e($code) ?>"<?= $code === $source ? ' selected' : '' ?>><?= e($label) ?></option>
        <?php endforeach; ?>
      </select>
    </div>
    <textarea id="text" name="text" rows="5" maxlength="2000" required
      placeholder="Ex. : Hello, how are you?"><?= e($text) ?></textarea>
    <button type="submit">Traduire</button>
  </form>

  <?php if ($error !== null): ?>
    <div class="error" role="alert"><?= e($error) ?></div>
  <?php endif; ?>

  <?php if ($result !== null): ?>
    <section class="result-block">
      <label>Darija</label>
      <div class="result" dir="rtl" lang="ar"><?= e($result['translation']) ?></div>
      <div class="meta">
        <?= e($result['model']) ?> · <?= $result['durationMs'] ?> ms<?= $result['cached'] ? ' · depuis le cache' : '' ?> · transport <?= e($client->transport()) ?>
      </div>
    </section>
  <?php endif; ?>
</main>
</body>
</html>
