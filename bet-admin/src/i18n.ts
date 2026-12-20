export type AdminLanguage = 'en' | 'am';
const text: Record<AdminLanguage, Record<string, string>> = {
  en: { Overview: 'Overview', 'Sports Management': 'Sports Management', Trading: 'Trading', 'Betting Operations': 'Betting Operations', 'Player Management': 'Player Management', Finance: 'Finance', 'Risk and Compliance': 'Risk and Compliance', Reports: 'Reports', Administration: 'Administration', Dashboard: 'Dashboard', Refresh: 'Refresh', Search: 'Search', Connect: 'Connect', Language: 'Language', 'Operations console': 'Operations console' },
  am: { Overview: 'አጠቃላይ እይታ', 'Sports Management': 'የስፖርት አስተዳደር', Trading: 'Trading', 'Betting Operations': 'Betting Operations', 'Player Management': 'የተጫዋች አስተዳደር', Finance: 'Finance', 'Risk and Compliance': 'Risk and Compliance', Reports: 'ሪፖርቶች', Administration: 'አስተዳደር', Dashboard: 'ዳሽቦርድ', Refresh: 'አድስ', Search: 'ፈልግ', Connect: 'አገናኝ', Language: 'ቋንቋ', 'Operations console': 'የአሠራር ማዕከል' },
};
export const adminText = (language: AdminLanguage, key: string) => text[language][key] ?? text.en[key] ?? key;
