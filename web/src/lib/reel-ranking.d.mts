type Reel={id:string;ownerUid:string;status:string;createdAtMs:number;likesCount:number;commentsCount:number;viewsCount:number};
type Flags=Record<string,boolean>;
export function rankReels(rows:Reel[],following?:Flags,liked?:Flags,seen?:Flags,now?:number):string[];
