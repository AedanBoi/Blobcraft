(function () {
  const path = (location.pathname.split("/").pop() || "index.html").toLowerCase();
  document.querySelectorAll("nav.side a.nav-link").forEach((a) => {
    const href = (a.getAttribute("href") || "").split("/").pop().toLowerCase();
    if (href === path || (path === "" && href === "index.html")) {
      a.classList.add("active");
    }
  });

  const btn = document.querySelector(".menu-btn");
  const nav = document.querySelector("nav.side");
  if (btn && nav) {
    btn.addEventListener("click", () => nav.classList.toggle("open"));
  }
})();
