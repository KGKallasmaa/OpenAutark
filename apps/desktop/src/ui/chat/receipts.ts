// What the ticks of an own message say. 'sent': stored on the connected PC. 'delivered': an addressed agent is homed on
// this PC (a stored line has reached it). 'seen': that agent had the line in a model call – its member cursor
// (Member.readSeq: the last seq delivered into its context) moves only when a turn ends done with the line in its input
// (agents/turn-finish.ts) or when it answers caught up, so a cursor at or past the line is the proof. Sync never moves an
// agent's cursor here, and a cursor of an agent on another PC counts for nothing (seqs are per PC): both stay 'sent'.
// Owns: interpreting confirmed messages for the UI. Never: estimates remote delivery.
import type { Member, Message } from '../../shared/model/chat.ts';
import { HUMAN_ID } from '../../shared/ids.ts';

export type Receipt = 'sent' | 'delivered' | 'seen';

export function receiptFor(message: Message, members: readonly Member[], here: (agentId: string) => boolean): Receipt | undefined {
  if (message.authorId !== HUMAN_ID || message.authorKind !== 'human' || message.state !== 'final'
    || (message.kind !== 'text' && message.kind !== 'answer')) return undefined;
  const recipients = members.filter((member) => member.leftAt === undefined && member.memberId !== HUMAN_ID);
  const named = recipients.filter((member) => message.mentions.includes(member.memberId));
  const addressed = message.mentions.length ? named : recipients;
  // In a group the final responder may not be known. Count only if every possible recipient's PC is here.
  if (!addressed.length || !addressed.every((member) => member.kind === 'agent' && here(member.memberId))) return 'sent';
  // Named agents must each have had it; an open line in a group is answered by one pick, so one agent's call is enough.
  const had = (member: Member) => member.readSeq >= message.seq;
  return (message.mentions.length ? addressed.every(had) : addressed.some(had)) ? 'seen' : 'delivered';
}
