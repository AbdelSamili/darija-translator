// Petits composants réutilisés par les deux écrans.
import { ActivityIndicator, Pressable, StyleSheet, Text, View } from "react-native";
import { colors } from "./theme";

export function Button({ title, onPress, disabled, loading, variant = "primary", accessibilityLabel }) {
  const secondary = variant === "secondary";
  return (
    <Pressable
      onPress={onPress}
      disabled={disabled || loading}
      accessibilityRole="button"
      accessibilityLabel={accessibilityLabel || title}
      accessibilityState={{ disabled: !!(disabled || loading), busy: !!loading }}
      style={({ pressed }) => [
        styles.button,
        secondary ? styles.secondary : styles.primary,
        (disabled || loading) && styles.disabled,
        pressed && styles.pressed,
      ]}
    >
      {loading ? (
        <ActivityIndicator color={secondary ? colors.primary : colors.primaryText} />
      ) : (
        <Text style={[styles.buttonText, secondary && styles.secondaryText]}>{title}</Text>
      )}
    </Pressable>
  );
}

/** Message d'erreur ou de succès, avec action facultative. */
export function Notice({ kind = "error", message, actionTitle, onAction }) {
  if (!message) return null;
  const ok = kind === "success";
  return (
    <View
      accessibilityLiveRegion="polite"
      style={[styles.notice, { backgroundColor: ok ? colors.successBg : colors.dangerBg }]}
    >
      <Text style={[styles.noticeText, { color: ok ? colors.success : colors.danger }]}>{message}</Text>
      {actionTitle ? (
        <Pressable onPress={onAction} accessibilityRole="button" hitSlop={8}>
          <Text style={styles.noticeAction}>{actionTitle}</Text>
        </Pressable>
      ) : null}
    </View>
  );
}

const styles = StyleSheet.create({
  button: {
    minHeight: 48,
    borderRadius: 10,
    paddingHorizontal: 18,
    alignItems: "center",
    justifyContent: "center",
  },
  primary: { backgroundColor: colors.primary },
  secondary: { backgroundColor: colors.card, borderWidth: 1, borderColor: colors.primary },
  disabled: { opacity: 0.5 },
  pressed: { opacity: 0.8 },
  buttonText: { color: colors.primaryText, fontSize: 16, fontWeight: "600" },
  secondaryText: { color: colors.primary },
  notice: { borderRadius: 10, padding: 12, gap: 8 },
  noticeText: { fontSize: 15, lineHeight: 21 },
  noticeAction: { color: colors.primary, fontWeight: "600", fontSize: 15 },
});
