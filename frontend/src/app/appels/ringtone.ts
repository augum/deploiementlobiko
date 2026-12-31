/** Sonnerie générée par le navigateur (aucun fichier audio). Renvoie la fonction d'arrêt. */
export function playRingtone(kind: "incoming" | "outgoing") {
  if (typeof AudioContext === "undefined") return () => undefined;
  const ctx = new AudioContext();
  const [frequencies, volume, period] =
    kind === "incoming" ? ([[880, 660], 0.15, 2000] as const) : ([[440], 0.05, 4000] as const);

  const ring = () => {
    if (ctx.state === "suspended") void ctx.resume().catch(() => undefined);
    frequencies.forEach((frequency, i) => {
      const at = ctx.currentTime + i * 0.4;
      const oscillator = ctx.createOscillator();
      const gain = ctx.createGain();
      oscillator.frequency.value = frequency;
      gain.gain.setValueAtTime(0, at);
      gain.gain.linearRampToValueAtTime(volume, at + 0.05);
      gain.gain.linearRampToValueAtTime(0, at + 0.38);
      oscillator.connect(gain).connect(ctx.destination);
      oscillator.start(at);
      oscillator.stop(at + 0.4);
    });
  };

  ring();
  const id = setInterval(ring, period);
  return () => {
    clearInterval(id);
    void ctx.close();
  };
}
