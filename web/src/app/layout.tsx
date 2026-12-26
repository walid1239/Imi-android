import type { Metadata, Viewport } from 'next';
import { headers } from 'next/headers';
import { PwaRegister } from '@/components/pwa-register';
import { ThemeSync } from '@/components/theme-controls';
import './globals.css';

export const dynamic = 'force-dynamic';

export const metadata: Metadata = {
  title: 'IMI — تواصل وتعلّم',
  description: 'IMI منصة اجتماعية وتعليمية عربية للمحادثات والحالات ومقاطع الفيديو والتعلّم.',
  openGraph: { title: 'IMI — تواصل وتعلّم', description: 'مساحة عربية تجمع التواصل والتعلّم.', siteName: 'IMI', locale: 'ar_MA', type: 'website' },
  twitter: { card: 'summary', title: 'IMI — تواصل وتعلّم', description: 'منصة اجتماعية وتعليمية عربية.' },
  applicationName: 'IMI',
  manifest: '/manifest.webmanifest',
  icons: { icon: '/icons/imi.svg' },
};

export const viewport: Viewport = {
  themeColor: '#ffffff',
  width: 'device-width',
  initialScale: 1,
};

export default async function RootLayout({ children }: Readonly<{ children: React.ReactNode }>) {
  // Reading request headers opts the production App Router render into the
  // request context from which Next.js extracts the CSP nonce for its scripts.
  const requestHeaders = await headers();
  const nonce = requestHeaders.get('x-nonce') ?? undefined;

  return (
    <html lang="ar" dir="rtl" data-theme="light" suppressHydrationWarning>
      <head>
        {/* eslint-disable-next-line @next/next/no-page-custom-font */}
        <link
          rel="stylesheet"
          nonce={nonce}
          href="https://fonts.googleapis.com/css2?family=Cairo:wght@400;600;700;800;900&display=swap"
        />
      </head>
      <body>
        <PwaRegister />
        <ThemeSync />
        {children}
      </body>
    </html>
  );
}
