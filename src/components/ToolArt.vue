<template>
  <svg class="art" viewBox="0 0 480 200" fill="none" aria-hidden="true">
    <defs>
      <linearGradient id="face" x2=".8" y2="1">
        <stop stop-color="#21677c"/><stop offset="1" stop-color="#102d4b"/>
      </linearGradient>
      <linearGradient id="case" x2=".86" y2=".5">
        <stop stop-color="#f3fffe"/><stop offset=".56" stop-color="#8df6e3"/><stop offset="1" stop-color="#31c7b8"/>
      </linearGradient>
      <linearGradient id="edge">
        <stop stop-color="#59d8c7"/><stop offset=".52" stop-color="#12ad9e"/><stop offset=".54" stop-color="#048e89"/><stop offset="1" stop-color="#007a80"/>
      </linearGradient>
      <linearGradient id="tile" x2=".2" y2="1">
        <stop stop-color="white"/><stop offset="1" stop-color="#b6f2e8"/>
      </linearGradient>
      <pattern id="mesh" width="78" height="36" patternUnits="userSpaceOnUse">
        <path d="m0 0 78 36M0 36 78 0" stroke="#3cb6ac" stroke-width=".65" opacity=".32"/>
      </pattern>
      <linearGradient id="fade"><stop stop-color="white" stop-opacity="0"/><stop offset=".58" stop-color="white"/></linearGradient>
      <mask id="mask"><rect width="480" height="200" fill="url(#fade)"/></mask>
      <filter id="soft" x="-50%" width="200%" y="-100%" height="300%"><feGaussianBlur stdDeviation="6"/></filter>
      <g id="block" stroke-linejoin="round" stroke-width=".7">
        <path d="M0 0v17l17 9 17-9V0" fill="url(#edge)" stroke="#149e9a"/>
        <path d="m0 0 17-9 17 9-17 9Z" fill="url(#case)" stroke="#eaffff"/>
      </g>
    </defs>
    <g mask="url(#mask)">
      <rect width="480" height="200" fill="url(#mesh)"/>
      <path d="m2 125 104-48 51 23 88-41M55 178l92-43 88 41 88-41 76 35 92-43M479 39l-81 38-50-23-84 38" stroke="white" stroke-width="2"/>
      <g stroke="#fff" stroke-width="2" fill="#48cdba">
        <circle cx="147" cy="135" r="4"/><circle cx="106" cy="77" r="4"/><circle cx="399" cy="170" r="4"/><circle cx="398" cy="77" r="4"/>
      </g>
    </g>
    <path d="m163 140 96-40 118 48-94 43Z" fill="#197878" opacity=".23" filter="url(#soft)"/>
    <!-- 悬浮的分层底座 -->
    <g stroke-linejoin="round">
      <path d="M165 121v14q0 5 7 8l100 43q8 4 16 0l84-39q5-2 5-7v-14" fill="url(#edge)"/>
      <path d="m170 117 81-37q8-4 15-1l105 43q13 5 0 11l-83 38q-8 4-16 0l-101-43q-12-6-1-11Z" fill="url(#case)" stroke="#ebfffb"/>
      <path d="M177 111v12q0 4 6 7l89 38q8 4 16 0l72-34q6-3 6-7v-12" fill="url(#face)"/>
      <path d="m320 145 20-9" stroke="#68ffe1" stroke-width="3" stroke-linecap="round"/>
      <path d="m183 106 70-32q7-4 15-1l92 37q12 5 0 11l-72 34q-8 4-16 0l-89-38q-12-5 0-11Z" fill="url(#tile)" stroke="white" stroke-width="2"/>
      <path d="m203 111 60-26 78 31-61 27Z" fill="#88cec2" opacity=".65" filter="url(#soft)"/>
    </g>
    <!-- 终端窗口 -->
    <g transform="matrix(1 .39 0 1 207 13)">
      <rect x="9" y="-6" width="128" height="91" rx="11" fill="url(#edge)"/>
      <path d="m3 2 10-6q4-3 10-2h104q7 0 9 7l-9 6Z" fill="url(#case)"/>
      <rect width="128" height="91" rx="10" fill="url(#face)" stroke="#8eefe1" stroke-width="2"/>
      <path d="M1 21h126" stroke="#76dfdb" opacity=".5"/>
      <circle cx="13" cy="11" r="3" fill="#ffbb62"/><circle cx="23" cy="11" r="3" fill="#86fae1"/><circle cx="33" cy="11" r="3" fill="#65b9ec"/>
      <g stroke-linecap="round" stroke-linejoin="round">
        <path d="m17 38 13 10-13 10m18 1h16" stroke="white" stroke-width="5"/>
        <path d="M65 40h38M65 62h18M17 75h46" stroke="#46ead2" stroke-width="4"/>
        <path d="M65 51h18m9 0h18M91 62h13" stroke="#8cb3d0" stroke-width="4"/>
      </g>
    </g>
    <g transform="matrix(1 -.44 0 1 317 91)">
      <rect x="-5" y="-4" width="59" height="50" rx="10" fill="url(#case)"/>
      <rect width="59" height="50" rx="10" fill="url(#tile)" stroke="white" stroke-width="2"/>
      <path d="m19 17-9 8 9 8m20-16 9 8-9 8m-6-20-8 24" stroke="#048c87" stroke-width="4" stroke-linecap="round" stroke-linejoin="round"/>
    </g>
    <use href="#block" x="144" y="60"/><use href="#block" transform="translate(404 104) scale(.76)"/>
    <use href="#block" transform="translate(126 149) scale(.48)"/>
    <path d="M364 21v16m-8-8h16M183 87v10m-5-5h10M438 55v10m-5-5h10" stroke="#26aa9a" stroke-width="2.6" stroke-linecap="round"/>
    <path d="m199 117-21 28 14-1-3 18 24-32h-14l5-13Z" fill="#e9952d" stroke="#e9952d" stroke-width="3" stroke-linejoin="round"/>
    <path d="m196 115-21 28 14-1-3 18 24-32h-14l5-13Z" fill="#ffcd59" stroke="#ffe498" stroke-width="2" stroke-linejoin="round"/>
  </svg>
</template>
