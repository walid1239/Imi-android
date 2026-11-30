export function isJsonContentType(value: string | null): boolean;
export function readBoundedRequestText(request: Request, maxBytes: number): Promise<string>;
export function segmentClientIp(ip: string): string | null;
export function hashClientIp(headers: Headers, secret: string | undefined): string | null;
