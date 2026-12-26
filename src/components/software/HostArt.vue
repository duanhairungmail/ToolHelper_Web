<template>
  <svg viewBox="0 0 210 124" fill="none" aria-hidden="true" class="host-art">
    <defs>
      <linearGradient id="plate" x2=".8" y2="1"><stop stop-color="#fff"/><stop offset="1" stop-color="#bbd8ff"/></linearGradient>
      <linearGradient id="front" x2=".15" y2="1"><stop stop-color="#70abff"/><stop offset=".99" stop-color="#2862ea"/></linearGradient>
      <linearGradient id="side" x2=".9" y2=".4"><stop stop-color="#2653cc"/><stop offset="1" stop-color="#6b9bff"/></linearGradient>
      <linearGradient id="shield" x2=".85" y2=".7"><stop stop-color="#64e5d3"/><stop offset="1" stop-color="#00ac9e"/></linearGradient>
      <g id="unit" stroke-linejoin="round">
        <path d="M59 33l47-22 47 22v16l-47 23-47-23Z" fill="url(#side)" stroke="#fff" stroke-width="1.8"/>
        <path d="M59 33l47 22v17L59 49Z" fill="url(#front)"/>
        <path d="M59 33l47-23 47 23-47 23Z" fill="url(#plate)" stroke="white" stroke-width="1.4"/>
        <path d="M68 42l25 12v5L68 47z" fill="#174cc6"/>
        <path d="M71 46l8 4" stroke="#94f7ff" stroke-linecap="round" stroke-width="2.1"/>
        <path d="M99 57v3m18-5v4m5-6v4m5-6v4" stroke="#b7faff" stroke-width="2.4" stroke-linecap="round"/>
      </g>
    </defs>
    <g stroke="#bcd7ff" stroke-linejoin="round" stroke-linecap="round">
      <path d="M0 60l42 20 24-12m-64 9 41 20 20-10m145-32-49 24-21-10M38 37l34 17M178 36l-26 13m-6 37 22 10 42-20M53 112l32-15m74 17-26-12"/>
      <path d="M37 68V44m135 23V41M72 37V15m66 18V13" stroke-dasharray="2 4"/>
      <g fill="white" stroke-width="1.6"><circle cx="38" cy="37" r="3"/><circle cx="178" cy="36" r="3"/><circle cx="43" cy="97" r="3"/><circle cx="168" cy="96" r="3"/><circle cx="72" cy="15" r="2"/></g>
    </g>
    <path d="M40 85l66 34 66-34-66-32Z" fill="#cfe1ff"/>
    <path d="M40 80l66 33 66-33-66-32Z" fill="#e9f4ff" stroke="#a0c5ff"/>
    <use href="#unit" y="32"/><use href="#unit" y="15"/><use href="#unit" y="-2"/>
    <path d="M89 31l17-8 17 8-17 9Z" fill="#98c2ff" stroke="#fff" stroke-width="1.6"/>
    <path d="M99 31l7-3 7 3-7 3Z" fill="#528aff"/>
    <path d="M147 58q8 7 19 8v13q0 16-19 26-19-8-19-26V66q10 0 19-8" fill="#178ab4" opacity=".23"/>
    <path d="M145 54q9 7 19 8v13q0 16-19 26-19-9-19-26V62q10 0 19-8" fill="url(#shield)" stroke="#fff" stroke-width="3"/>
    <path d="M145 57v41q17-10 17-23V64q-8 0-17-7" fill="#009ca0" opacity=".27"/>
    <path d="m136 76 6 6 12-13" stroke="white" stroke-width="4.2" stroke-linecap="round" stroke-linejoin="round"/>
  </svg>
</template>
