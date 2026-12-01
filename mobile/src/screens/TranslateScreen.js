// Écran principal : saisie, traduction en darija (affichée de droite à gauche), copie, lecture à voix haute.
import { useEffect, useRef, useState } from "react";
import {
  KeyboardAvoidingView,
  Platform,
  ScrollView,
  StyleSheet,
  Text,
  TextInput,
  View,
} from "react-native";
import * as Clipboard from "expo-clipboard";
import { MAX_LENGTH, translate } from "../api";
import { loadSettings } from "../settings";
import { speakArabic, stopSpeaking } from "../speech";
import { Button, Notice } from "../components";
import { colors } from "../theme";

export default function TranslateScreen({ navigation }) {
  const [text, setText] = useState("");
  const [result, setResult] = useState(null);
  const [error, setError] = useState(null);
  const [loading, setLoading] = useState(false);
  const [copied, setCopied] = useState(false);
  const [speaking, setSpeaking] = useState(false);
  const [voiceLanguage, setVoiceLanguage] = useState(null);
  const [speechError, setSpeechError] = useState(null);
  const copiedTimer = useRef(null);

  useEffect(
    () => () => {
      clearTimeout(copiedTimer.current);
      stopSpeaking(); // on coupe la voix si on quitte l'écran
    },
    []
  );

  const trimmedLength = text.trim().length;
  const tooLong = trimmedLength > MAX_LENGTH;

  async function onTranslate() {
    setLoading(true);
    setError(null);
    setCopied(false);
    setSpeechError(null);
    if (speaking) {
      stopSpeaking();
      setSpeaking(false);
    }
    try {
      const settings = await loadSettings();
      setResult(await translate(text, settings));
    } catch (err) {
      setResult(null);
      setError(err);
    } finally {
      setLoading(false);
    }
  }

  async function onCopy() {
    if (!result?.translation) return;
    await Clipboard.setStringAsync(result.translation);
    setCopied(true);
    clearTimeout(copiedTimer.current);
    copiedTimer.current = setTimeout(() => setCopied(false), 2000);
  }

  async function onSpeak() {
    if (speaking) {
      await stopSpeaking();
      setSpeaking(false);
      return;
    }
    if (!result?.translation) return;
    setSpeechError(null);
    setSpeaking(true);
    try {
      setVoiceLanguage(await speakArabic(result.translation, { onEnd: () => setSpeaking(false) }));
    } catch (err) {
      setSpeaking(false);
      setSpeechError(err.message);
    }
  }

  return (
    <KeyboardAvoidingView style={styles.flex} behavior={Platform.OS === "ios" ? "padding" : undefined}>
      <ScrollView contentContainerStyle={styles.container} keyboardShouldPersistTaps="handled">
        <Text style={styles.label}>Texte à traduire (anglais)</Text>
        <TextInput
          style={styles.input}
          value={text}
          onChangeText={setText}
          placeholder="Ex. : Where is the train station?"
          placeholderTextColor={colors.muted}
          multiline
          textAlignVertical="top"
          accessibilityLabel="Texte à traduire"
        />
        <Text style={[styles.counter, tooLong && { color: colors.danger }]}>
          {trimmedLength} / {MAX_LENGTH}
        </Text>

        <Button
          title="Traduire"
          onPress={onTranslate}
          loading={loading}
          disabled={trimmedLength === 0 || tooLong}
        />

        {loading ? <Text style={styles.muted}>Traduction en cours…</Text> : null}

        <Notice
          message={error?.message}
          actionTitle={error?.needsSettings ? "Ouvrir les réglages" : undefined}
          onAction={() => navigation.navigate("Settings")}
        />

        {result ? (
          <View style={styles.card}>
            <Text style={styles.label}>Darija</Text>
            <Text style={styles.arabic} selectable>
              {result.translation}
            </Text>
            <Text style={styles.meta}>
              {result.model} · {result.durationMs} ms{result.cached ? " · depuis le cache" : ""}
              {voiceLanguage ? ` · voix ${voiceLanguage}` : ""}
            </Text>
            <Button
              title={speaking ? "Arrêter" : "Écouter"}
              variant="secondary"
              onPress={onSpeak}
              accessibilityLabel={speaking ? "Arrêter la lecture" : "Lire la traduction à voix haute"}
            />
            <Button
              title={copied ? "Copié ✓" : "Copier"}
              variant="secondary"
              onPress={onCopy}
              accessibilityLabel="Copier la traduction"
            />
            <Notice message={speechError} />
          </View>
        ) : null}
      </ScrollView>
    </KeyboardAvoidingView>
  );
}

const styles = StyleSheet.create({
  flex: { flex: 1, backgroundColor: colors.bg },
  container: { padding: 16, gap: 12 },
  label: { fontSize: 14, fontWeight: "600", color: colors.muted },
  input: {
    minHeight: 130,
    backgroundColor: colors.card,
    borderWidth: 1,
    borderColor: colors.border,
    borderRadius: 10,
    padding: 12,
    fontSize: 17,
    color: colors.text,
  },
  counter: { alignSelf: "flex-end", fontSize: 13, color: colors.muted, marginTop: -6 },
  muted: { color: colors.muted, textAlign: "center" },
  card: {
    backgroundColor: colors.card,
    borderRadius: 12,
    borderWidth: 1,
    borderColor: colors.border,
    padding: 16,
    gap: 12,
  },
  arabic: {
    fontSize: 24,
    lineHeight: 38,
    color: colors.text,
    writingDirection: "rtl",
    textAlign: "right",
  },
  meta: { fontSize: 12, color: colors.muted },
});
