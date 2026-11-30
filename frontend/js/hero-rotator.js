/* Haut de page : fait tourner les messages (candidats, entreprises, experts) toutes les 3 secondes.
   Pause au survol ou au clavier ; sans animation si l'utilisateur limite les mouvements. */
(function () {
  var box = document.querySelector("[data-hero-rotator]");
  if (!box) return;
  var items = box.querySelectorAll("li");
  if (items.length < 2) return;
  var i = 0;
  var paused = false;
  function show(n) {
    items.forEach(function (li, k) {
      var on = k === n;
      li.classList.toggle("is-on", on);
      li.setAttribute("aria-hidden", on ? "false" : "true");
    });
  }
  show(0);
  setInterval(function () {
    if (paused || document.hidden) return;
    i = (i + 1) % items.length;
    show(i);
  }, 3000);
  box.addEventListener("mouseenter", function () { paused = true; });
  box.addEventListener("mouseleave", function () { paused = false; });
  box.addEventListener("focusin", function () { paused = true; });
  box.addEventListener("focusout", function () { paused = false; });
})();
