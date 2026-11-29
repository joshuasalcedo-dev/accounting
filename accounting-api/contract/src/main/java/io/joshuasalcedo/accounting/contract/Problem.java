package io.joshuasalcedo.accounting.contract;

/**
 * Why a call was refused, as RFC 9457 problem details: over HTTP the response body, over Kafka the reply.
 *
 * @param status the HTTP status it stands for: 400 a request the books refuse, 404 no such thing, 409 changed meanwhile
 * @param title  what kind of problem, e.g. "Not found"
 * @param detail what exactly, e.g. "No bill BillId[value=...]"
 */
public record Problem(int status, String title, String detail) {
}
