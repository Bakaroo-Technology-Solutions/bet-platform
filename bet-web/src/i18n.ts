export type Language = 'en' | 'am';
const dictionaries: Record<Language, Record<string, string>> = {
  en: { sports: 'Sports', live: 'Live', slip: 'Bet slip', bets: 'My bets', wallet: 'Wallet', notifications: 'Notifications', account: 'Account', help: 'Help & safer play', signIn: 'Sign in', signOut: 'Sign out', skip: 'Skip to content', language: 'Language' },
  am: { sports: 'ስፖርቶች', live: 'በቀጥታ', bets: 'My bets', wallet: 'Wallet', notifications: 'ማሳወቂያዎች', account: 'መለያ', help: 'Help & safer play', signIn: 'ግባ', signOut: 'ውጣ', skip: 'ወደ ዋና ይዘት ዝለል', language: 'ቋንቋ' },
};
export const translate = (language: Language, key: string) => dictionaries[language][key] ?? dictionaries.en[key] ?? key;
