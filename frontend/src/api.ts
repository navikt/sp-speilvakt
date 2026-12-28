import type { Overstyring, Vaktplan } from './types';

export class ApiError extends Error {
    status: number;

    constructor(message: string, status: number) {
        super(message);
        this.status = status;
    }
}

export async function hentVaktplan(): Promise<Vaktplan> {
    const response = await fetch('/vaktplan');
    if (!response.ok) {
        throw new ApiError(await response.text(), response.status);
    }
    return (await response.json()) as Vaktplan;
}

export async function lagreOverstyringer(overstyringer: Overstyring[]): Promise<void> {
    const response = await fetch('/vaktplan', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify(overstyringer),
    });
    if (!response.ok) {
        throw new ApiError(await response.text(), response.status);
    }
}
