import './globals.css';

export const metadata = {
  title: 'Rung — milestone escrow',
  description: 'Milestone-based payment protection and human-reviewed disputes on Stellar testnet.',
};

export default function RootLayout({ children }) {
  return <html lang="en"><body>{children}</body></html>;
}
