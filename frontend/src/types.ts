export type Member = {
    name: string;
    slackId: string;
};

// Helgedager og helligdager har bare dato-feltet, ikke speilvakt-feltet.
export type Day = {
    date: string;
    speilvakt?: Member[];
};

// Sammendragene fra morgenmeldingen i Slack, uten navn og lenker. oppdatert er et tidspunkt i ISO 8601.
export type Vaktstatus = {
    sammendrag: string[];
    oppdatert: string;
};

// Alle i teamkanalen kan velges til speilvakt. status er null i noen sekunder etter at appen har startet.
export type Vaktplan = {
    personer: Member[];
    days: Day[];
    status: Vaktstatus | null;
};

export type Overstyring = {
    date: string;
    speilvakt: string[];
};
