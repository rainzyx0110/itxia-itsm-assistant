<template>
  <svg viewBox="-340 -218 680 450" aria-hidden="true" class="core-art">
    <defs>
      <linearGradient id="glass" x2="1" y2=".35">
        <stop stop-color="#ecfcff"/><stop offset=".28" stop-color="#9faaff"/>
        <stop offset=".56" stop-color="#edebff"/><stop offset=".92" stop-color="#9583ff"/><stop offset="1" stop-color="#f7ffff"/>
      </linearGradient>
      <linearGradient id="edge">
        <stop stop-color="#80d3ff"/><stop offset=".05" stop-color="#e1f6ff"/><stop offset=".1" stop-color="#8f9afa"/>
        <stop offset=".43" stop-color="#c3caff"/><stop offset=".5" stop-color="#f5fbff"/><stop offset=".6" stop-color="#9389ff"/>
        <stop offset=".94" stop-color="#7863ed"/><stop offset="1" stop-color="#ede7ff"/>
      </linearGradient>
      <linearGradient id="indigo" x1="0" y1="0" x2=".8" y2="1">
        <stop stop-color="#99f6ff"/><stop offset=".32" stop-color="#767eff"/><stop offset=".65" stop-color="#5338fa"/><stop offset="1" stop-color="#af79ff"/>
      </linearGradient>
      <linearGradient id="deep">
        <stop stop-color="#4871f8"/><stop offset=".05" stop-color="#968aff"/><stop offset=".13" stop-color="#4120cf"/>
        <stop offset=".46" stop-color="#7257ff"/><stop offset=".51" stop-color="#9682ff"/>
        <stop offset=".59" stop-color="#4c24e4"/><stop offset=".95" stop-color="#3218b6"/><stop offset="1" stop-color="#9f82ff"/>
      </linearGradient>
      <filter id="mist" x="-80%" y="-80%" width="260%" height="260%"><feGaussianBlur stdDeviation="17"/></filter>
      <path id="tile" d="M-136 -13 -24 -78 Q0 -91 24 -78 L136 -13 Q159 0 136 13 L24 78 Q0 91 -24 78 L-136 13 Q-159 0 -136 -13Z"/>
      <path id="side" d="M-147.5 0v21Q-148 28 -136 34L-24 99Q0 112 24 99L136 34Q148 28 147.5 21V0Z"/>
      <g id="plate" stroke="white" stroke-width="1.25">
        <use href="#side" fill="url(#edge)"/><use href="#tile" fill="url(#glass)"/>
        <use href="#tile" transform="scale(.94)" fill="none"/>
      </g>
      <g id="orb">
        <circle r="6" fill="#6959fc" stroke="white" stroke-width="2"/>
        <circle r="11" fill="none" stroke="#9088ff" opacity=".45"/>
      </g>
    </defs>
    <g fill="none" stroke="#847cfb" stroke-opacity=".3">
      <ellipse rx="298" ry="158" cy="15" stroke-dasharray="4 6"/>
      <ellipse rx="253" ry="132" cy="15"/>
      <path d="M-326 173 293 -173M-297 -169 325 178M0 -216V220" stroke-dasharray="3 6"/>
    </g>
    <use href="#orb" x="-197" y="-68"/><use href="#orb" x="194" y="100"/><use href="#orb" x="270" y="-52"/>
    <ellipse cy="106" rx="116" ry="54" fill="#6555fb" opacity=".35" filter="url(#mist)"/>
    <use href="#plate" y="59"/>
    <use href="#tile" y="44" fill="#684cff" opacity=".42" filter="url(#mist)"/>
    <use href="#plate" y="10"/>
    <g class="hovering">
      <use href="#tile" y="-18" fill="#4830ff" opacity=".65" filter="url(#mist)"/>
      <g transform="translate(0 -64)">
        <use href="#side" fill="url(#deep)" stroke="#e8eaff"/>
        <use href="#tile" fill="url(#indigo)" stroke="#fbfbff" stroke-width="2"/>
        <use href="#tile" transform="scale(.94)" fill="none" stroke="#fff" opacity=".45"/>
        <path fill="white" d="M0 -47 Q7 -7 75 0 Q7 7 0 47 Q-7 7 -75 0 Q-7 -7 0 -47 M50 -41 Q51 -30 70 -28 Q51 -26 50 -15 Q49 -26 30 -28 Q49 -30 50 -41"/>
        <g fill="#d4faff"><circle v-for="i in 3" :key="i" :cx="80+i*11" :cy="53-i*6.3" r="2.4"/></g>
      </g>
    </g>
  </svg>
</template>
<style scoped>
.core-art { display: block; width: 100%; overflow: visible; }
.hovering { animation: hover 3.6s cubic-bezier(.45,0,.55,1) infinite alternate; }
@keyframes hover { to { transform: translateY(-12px); } }
</style>
