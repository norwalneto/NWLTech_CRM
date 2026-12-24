import { Component, computed, input } from '@angular/core';

const paths:Record<string,string>={
  grid:'M3 3h7v7H3z M14 3h7v7h-7z M3 14h7v7H3z M14 14h7v7h-7z',
  pipeline:'M4 4h5v16H4z M10 4h5v10h-5z M16 4h4v13h-4z',
  users:'M16 21v-2a4 4 0 0 0-4-4H6a4 4 0 0 0-4 4v2 M9 11a4 4 0 1 0 0-8 4 4 0 0 0 0 8 M22 21v-2a4 4 0 0 0-3-3.9 M16 3a4 4 0 0 1 0 8',
  message:'M21 11.5a8.8 8.8 0 0 1-9 9 9.7 9.7 0 0 1-4-.9L3 21l1.5-5a8.7 8.7 0 0 1-1-4.5 9 9 0 0 1 18 0z M8 12h.1 M12 12h.1 M16 12h.1',
  whatsapp:'M20.3 11.5a8.4 8.4 0 0 1-12.3 7.6L3 20.5l1.5-5a8.4 8.4 0 1 1 15.8-4z M8.6 7.6c.4-.4.9-.4 1.2.3l.7 1.4c.2.4-.1.7-.4 1.1.6 1.2 1.4 2 2.6 2.6.4-.4.7-.7 1.1-.5l1.6.8c.5.3.5.8.1 1.1-.7.7-1.8.8-3.2 0-2-1-3.6-2.7-4.5-4.5-.6-1.6-.2-2 .7-2.3z',
  phone:'M7 3H4c-1 0-2 1-2 2 0 9 8 17 17 17 1 0 2-1 2-2v-3l-5-2-2 2C10 15 9 14 7 10l2-2-2-5z',
  check:'M9 12l3 3L22 5 M20 12v7h-2 M4 4h12 M4 4v16h12',
  spark:'M12 2l2.6 7.4L22 12l-7.4 2.6L12 22l-2.6-7.4L2 12l7.4-2.6L12 2z M19 2v4 M17 4h4',
  settings:'M12 9a3 3 0 1 0 0 6 3 3 0 0 0 0-6z M3 12l2-2 .2-3 3 .3L11 4l2 1 2 2 3-.3.2 3L21 12l-2 2-.2 3-3-.3L13 20l-2-1-2-2-3 .3-.2-3L3 12z',
  search:'M10.5 18a7.5 7.5 0 1 0 0-15 7.5 7.5 0 0 0 0 15z M16 16l5 5',
  arrow:'M4 12h15 M13 6l6 6-6 6',
  chevron:'M9 18l6-6-6-6',
  plus:'M12 5v14 M5 12h14',
  refresh:'M20 11a8 8 0 0 0-14-5L3 9 M3 3v6h6 M4 13a8 8 0 0 0 14 5l3-3 M21 21v-6h-6',
  logout:'M10 17l5-5-5-5 M15 12H3 M14 3h5a2 2 0 0 1 2 2v14a2 2 0 0 1-2 2h-5',
  close:'M6 6l12 12 M18 6L6 18',
  file:'M5 3h10l4 4v14H5z M15 3v5h4 M8 12h8 M8 16h8',
  send:'M22 2L8 16 M22 2L15 22l-5-10L2 8z',
  clock:'M12 22a10 10 0 1 0 0-20 10 10 0 0 0 0 20z M12 6v6l4 2',
  archive:'M4 9v12h16V9 M3 3h18v6H3z M9 13h6',
  shield:'M12 22s8-4 8-11V5l-8-3-8 3v6c0 7 8 11 8 11z M8 12l3 3 5-6',
  menu:'M4 6h16 M4 12h16 M4 18h16',
  chart:'M4 3v17h17 M7 16l4-5 4 2 5-7',
  more:'M5 12h.1 M12 12h.1 M19 12h.1',
};
@Component({selector:'crm-icon',template:'<svg aria-hidden="true" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.65" stroke-linecap="round" stroke-linejoin="round"><path [attr.d]="path()"/></svg>',host:{'class':'icon'}})
export class Icon{readonly name=input.required<string>();readonly path=computed(()=>paths[this.name()]??paths['more']);}

