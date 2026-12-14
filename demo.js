const demo = document.querySelector(".demo");
const code = demo.querySelector("#example-code");
const tools = demo.querySelector(".demo-tools");
const views = [...demo.querySelectorAll("[data-view]")];
const copy = demo.querySelector(".copy");
const status = demo.querySelector(".demo-status");

const after = code.innerHTML;
const before = after.replaceAll(/^[ \t]*<span class="syntax-insert">[^\n]+\n/gm, "");
const messages = {
  before: "The Java mappings before NullNotion is applied.",
  after: "Two annotations added from column constraints."
};

function display(view) {
  code.innerHTML = view === "after" ? after : before;
  for (const button of views) {
    button.setAttribute("aria-pressed", String(button.dataset.view === view));
  }
  status.textContent = messages[view];
}

for (const button of views) {
  button.addEventListener("click", () => display(button.dataset.view));
}

copy.hidden = !navigator.clipboard;
copy.addEventListener("click", async () => {
  try {
    const imports = code.querySelector(".syntax-insert")
      ? "import org.jetbrains.annotations.NotNull;\nimport org.jetbrains.annotations.Nullable;\n"
      : "";
    const example = "import jakarta.persistence.Column;\nimport jakarta.persistence.Entity;\nimport jakarta.persistence.Table;\n"
      + imports + "\n" + code.textContent + "\n";
    await navigator.clipboard.writeText(example);
    status.textContent = "Java example copied with imports.";
  } catch {
    status.textContent = "Clipboard unavailable. Select the example and copy it manually.";
  }
});

tools.hidden = false;
