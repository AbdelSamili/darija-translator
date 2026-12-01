// Page ouverte dans un onglet pour obtenir l'autorisation du micro au nom de l'extension.
// getUserMedia() déclenche ici la demande de Chrome ; une fois accordée à l'origine chrome-extension://<id>,
// la reconnaissance vocale du panneau latéral fonctionne sans nouvelle demande.

const statusEl = document.getElementById("status");
const grantBtn = document.getElementById("grant");
document.getElementById("origin").textContent = location.origin;

function show(kind, text) {
  statusEl.className = `notice ${kind}`;
  statusEl.textContent = text;
  statusEl.hidden = false;
}

function showGranted() {
  show("ok", "Micro autorisé. Vous pouvez fermer cet onglet et cliquer sur le bouton micro du panneau.");
  grantBtn.disabled = true;
}

async function requestMic() {
  try {
    const stream = await navigator.mediaDevices.getUserMedia({ audio: true });
    stream.getTracks().forEach((t) => t.stop()); // on voulait seulement l'autorisation
    showGranted();
  } catch (err) {
    if (err.name === "NotAllowedError") {
      show(
        "error",
        "Accès au micro refusé. Pour le réautoriser : icône à gauche de la barre d'adresse → Micro → Autoriser, " +
          "ou chrome://settings/content/microphone, puis recliquez sur le bouton."
      );
    } else if (err.name === "NotFoundError") {
      show("error", "Aucun micro détecté. Branchez ou activez un micro, puis réessayez.");
    } else {
      show("error", `Impossible d'accéder au micro : ${err.message || err.name}`);
    }
  }
}

grantBtn.addEventListener("click", requestMic);

navigator.permissions?.query({ name: "microphone" }).then((status) => {
  if (status.state === "granted") showGranted();
  status.onchange = () => status.state === "granted" && showGranted();
}).catch(() => {});
