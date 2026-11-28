let context: AudioContext | undefined
export async function playNotificationSound() {
 try {
  context ||= new AudioContext()
  if(context.state==='suspended')await context.resume()
  const oscillator=context.createOscillator(),gain=context.createGain()
  oscillator.frequency.value=660;gain.gain.setValueAtTime(0.03,context.currentTime)
  gain.gain.exponentialRampToValueAtTime(0.001,context.currentTime+0.15)
  oscillator.connect(gain);gain.connect(context.destination)
  oscillator.start();oscillator.stop(context.currentTime+0.15)
 } catch { /* Browser audio permissions may require a user gesture. */ }
}
