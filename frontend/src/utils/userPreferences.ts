export interface UserPreferences { message: boolean; sound: boolean; desktop: boolean; showOnline: boolean; allowPm: boolean }
export function readUserPreferences(): UserPreferences {
 const defaults = { message:true, sound:false, desktop:false, showOnline:true, allowPm:true }
 try { return { ...defaults, ...JSON.parse(localStorage.getItem(`im:preferences:${localStorage.getItem('userId')}`)||'{}') } } catch { return defaults }
}
export function writeUserPreferences(value: UserPreferences) { localStorage.setItem(`im:preferences:${localStorage.getItem('userId')}`,JSON.stringify(value)) }
