// Point d'entrée : navigation entre l'écran de traduction et les réglages.
import { Pressable, Text } from "react-native";
import { NavigationContainer } from "@react-navigation/native";
import { createNativeStackNavigator } from "@react-navigation/native-stack";
import { StatusBar } from "expo-status-bar";
import TranslateScreen from "./src/screens/TranslateScreen";
import SettingsScreen from "./src/screens/SettingsScreen";
import { colors } from "./src/theme";

const Stack = createNativeStackNavigator();

export default function App() {
  return (
    <NavigationContainer>
      <StatusBar style="dark" />
      <Stack.Navigator
        screenOptions={{
          headerStyle: { backgroundColor: colors.bg },
          headerTintColor: colors.primary,
          headerTitleStyle: { color: colors.text },
          contentStyle: { backgroundColor: colors.bg },
        }}
      >
        <Stack.Screen
          name="Translate"
          component={TranslateScreen}
          options={({ navigation }) => ({
            title: "Darija Translator",
            headerRight: () => (
              <Pressable
                onPress={() => navigation.navigate("Settings")}
                accessibilityRole="button"
                hitSlop={10}
              >
                <Text style={{ color: colors.primary, fontSize: 16, fontWeight: "600" }}>Réglages</Text>
              </Pressable>
            ),
          })}
        />
        <Stack.Screen name="Settings" component={SettingsScreen} options={{ title: "Réglages" }} />
      </Stack.Navigator>
    </NavigationContainer>
  );
}
