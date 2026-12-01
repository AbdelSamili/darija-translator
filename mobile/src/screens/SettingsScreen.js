// Écran Réglages : URL du serveur et identifiants, stockés avec expo-secure-store.
import { useEffect, useState } from "react";
import {
  ActivityIndicator,
  KeyboardAvoidingView,
  Platform,
  ScrollView,
  StyleSheet,
  Text,
  TextInput,
  View,
} from "react-native";
import { checkConnection } from "../api";
import { loadSettings, saveSettings } from "../settings";
import { normalizeServerUrl } from "../url";
import { DEFAULT_SERVER_URL } from "../config";
import { Button, Notice } from "../components";
import { colors } from "../theme";

export default function SettingsScreen() {
  const [form, setForm] = useState(null);
  const [notice, setNotice] = useState(null); // { kind, message }
  const [busy, setBusy] = useState(null); // "save" | "test"

  useEffect(() => {
    loadSettings().then(setForm, (err) => setNotice({ kind: "error", message: err.message }));
  }, []);

  if (!form) {
    return (
      <View style={[styles.flex, styles.center]}>
        <ActivityIndicator color={colors.primary} />
      </View>
    );
  }

  const set = (key) => (value) => setForm((f) => ({ ...f, [key]: value }));

  /** Valide le formulaire ; renvoie les réglages normalisés ou null (avec message). */
  function validated() {
    try {
      const serverUrl = normalizeServerUrl(form.serverUrl);
      const username = form.username.trim();
      if (!username || !form.password) throw new Error("Renseignez l'utilisateur et le mot de passe.");
      return { serverUrl, username, password: form.password };
    } catch (err) {
      setNotice({ kind: "error", message: err.message });
      return null;
    }
  }

  async function onSave() {
    const settings = validated();
    if (!settings) return;
    setBusy("save");
    try {
      await saveSettings(settings);
      setForm(settings);
      setNotice({ kind: "success", message: "Réglages enregistrés." });
    } catch (err) {
      setNotice({ kind: "error", message: `Enregistrement impossible : ${err.message}` });
    } finally {
      setBusy(null);
    }
  }

  async function onTest() {
    const settings = validated();
    if (!settings) return;
    setBusy("test");
    setNotice(null);
    try {
      const { result } = await checkConnection(settings);
      setNotice({
        kind: "success",
        message: `Connexion réussie. « Hello » → ${result.translation} (${result.model})`,
      });
    } catch (err) {
      setNotice({ kind: "error", message: err.message });
    } finally {
      setBusy(null);
    }
  }

  return (
    <KeyboardAvoidingView style={styles.flex} behavior={Platform.OS === "ios" ? "padding" : undefined}>
      <ScrollView contentContainerStyle={styles.container} keyboardShouldPersistTaps="handled">
        <Field
          label="URL du serveur"
          hint={`IP du PC sur le Wi-Fi, pas localhost. Par défaut : ${DEFAULT_SERVER_URL}`}
          value={form.serverUrl}
          onChangeText={set("serverUrl")}
          keyboardType="url"
          placeholder="http://192.168.1.10:9080"
        />
        <Field label="Utilisateur" value={form.username} onChangeText={set("username")} placeholder="alice" />
        <Field
          label="Mot de passe"
          value={form.password}
          onChangeText={set("password")}
          secureTextEntry
          placeholder="••••••••"
        />
        <Text style={styles.hint}>Les identifiants sont chiffrés sur l'appareil (expo-secure-store).</Text>

        <Notice kind={notice?.kind} message={notice?.message} />

        <Button title="Enregistrer" onPress={onSave} loading={busy === "save"} disabled={!!busy} />
        <Button
          title="Tester la connexion"
          variant="secondary"
          onPress={onTest}
          loading={busy === "test"}
          disabled={!!busy}
        />
      </ScrollView>
    </KeyboardAvoidingView>
  );
}

function Field({ label, hint, ...inputProps }) {
  return (
    <View style={styles.field}>
      <Text style={styles.label}>{label}</Text>
      <TextInput
        style={styles.input}
        autoCapitalize="none"
        autoCorrect={false}
        placeholderTextColor={colors.muted}
        accessibilityLabel={label}
        {...inputProps}
      />
      {hint ? <Text style={styles.hint}>{hint}</Text> : null}
    </View>
  );
}

const styles = StyleSheet.create({
  flex: { flex: 1, backgroundColor: colors.bg },
  center: { alignItems: "center", justifyContent: "center" },
  container: { padding: 16, gap: 14 },
  field: { gap: 6 },
  label: { fontSize: 14, fontWeight: "600", color: colors.muted },
  input: {
    minHeight: 48,
    backgroundColor: colors.card,
    borderWidth: 1,
    borderColor: colors.border,
    borderRadius: 10,
    paddingHorizontal: 12,
    fontSize: 16,
    color: colors.text,
  },
  hint: { fontSize: 12, color: colors.muted },
});
