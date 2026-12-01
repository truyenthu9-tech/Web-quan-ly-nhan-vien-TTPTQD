import React from 'react';

const paths = {
  layers:'m12 2 10 5-10 5L2 7l10-5Zm-10 10 10 5 10-5M2 17l10 5 10-5',
  users:'M16 21v-2a4 4 0 0 0-4-4H6a4 4 0 0 0-4 4v2m20 0v-2a4 4 0 0 0-3-3.87M18 3.13a4 4 0 0 1 0 7.75M13 7a4 4 0 1 1-8 0 4 4 0 0 1 8 0Z',
  chart:'M3 3v18h18M8 15v2m5-6v6m5-10v10',
  shield:'M12 22s7-3.5 7-10V5l-7-3-7 3v7c0 6.5 7 10 7 10Zm-3-10 2 2 4-4',
  calendar:'M4 6h16v15H4zM4 10h16M8 3v5m8-5v5m-7 7 2 2 4-4',
  bell:'M18 8a6 6 0 0 0-12 0c0 7-3 7-3 9h18c0-2-3-2-3-9Zm-8 12a2 2 0 0 0 4 0',
  folder:'M3 6h7l2 2h9v12H3V6Z',
  arrow:'M4 12h15m-6-6 6 6-6 6',
  back:'M19 12H4m6-6-6 6 6 6',
  chevron:'m9 6 6 6-6 6',
  menu:'M4 6h16M4 12h16M4 18h16',
  close:'m6 6 12 12M18 6 6 18',
  logout:'M10 17l5-5-5-5m5 5H3m11-8h6v16h-6',
  plus:'M12 5v14M5 12h14',
  search:'M15.5 15.5 21 21M18 11a7 7 0 1 1-14 0 7 7 0 0 1 14 0Z',
  check:'m5 12 4 4L19 6',
  alert:'M12 8v4m0 4h.01M22 20H2L12 3l10 17Z',
  file:'M13 3H5v18h14V9l-6-6Zm0 0v6h6M8 13h8m-8 4h8',
  upload:'M12 16V3m-5 5 5-5 5 5M4 16v5h16v-5',
  map:'m3 6 6-3 6 3 6-3v15l-6 3-6-3-6 3V6Zm6-3v15m6-12v15',
  swap:'M4 8h16m-4-4 4 4-4 4m4 4H4m4-4-4 4 4 4',
  eye:'M2 12s4-6 10-6 10 6 10 6-4 6-10 6-10-6-10-6Zm13 0a3 3 0 1 1-6 0 3 3 0 0 1 6 0Z',
  eyeOff:'M3 3l18 18m-4-4c-1.4.6-3.1 1-5 1-6 0-10-6-10-6s1.3-2 3.5-3.7m3-1.6c1-.4 2.2-.7 3.5-.7 6 0 10 6 10 6s-.7 1.1-2 2.4',
};

export function Icon({ name, size = 20 }) {
  return <svg aria-hidden="true" width={size} height={size} viewBox="0 0 24 24" fill="none" stroke="currentColor"
    strokeWidth="1.7" strokeLinecap="round" strokeLinejoin="round"><path d={paths[name]} /></svg>;
}
