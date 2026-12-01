// Service worker : menu contextuel et transmission du texte sélectionné au panneau latéral.

const MENU_ID = "translate-to-darija";

chrome.runtime.onInstalled.addListener(() => {
  chrome.contextMenus.create({
    id: MENU_ID,
    title: "Traduire en darija",
    contexts: ["selection"],
  });
});

// Un clic sur l'icône de l'extension ouvre aussi le panneau.
chrome.sidePanel.setPanelBehavior({ openPanelOnActionClick: true }).catch(console.error);

chrome.contextMenus.onClicked.addListener((info, tab) => {
  if (info.menuItemId !== MENU_ID || !info.selectionText) return;

  // sidePanel.open() doit être appelé immédiatement, dans le geste de l'utilisateur (pas après un await).
  const opening = tab?.windowId !== undefined
    ? chrome.sidePanel.open({ windowId: tab.windowId })
    : Promise.reject(new Error("Onglet inconnu"));
  opening.catch((err) => console.error("Ouverture du panneau impossible :", err));

  const pending = { text: info.selectionText.trim(), id: Date.now() };

  // Panneau pas encore ouvert : il lira ce texte au chargement.
  chrome.storage.session.set({ pendingSelection: pending });

  // Panneau déjà ouvert : il reçoit le message directement.
  chrome.runtime.sendMessage({ type: "translate-selection", ...pending }).catch(() => {
    // Aucun panneau à l'écoute pour l'instant : normal, il utilisera storage.session.
  });
});
