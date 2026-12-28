import crypto from "node:crypto";
const part = (o) => Buffer.from(JSON.stringify(o)).toString("base64url");
export function sign(claims, secret = process.env.JWT_SECRET) {
  const body = `${part({ alg: "HS256", typ: "JWT" })}.${part({ exp: Math.floor(Date.now() / 1000) + 7200, ...claims })}`;
  return `${body}.${crypto.createHmac("sha256", secret).update(body).digest("base64url")}`;
}
if (process.argv[2] === "service") console.log(sign({ role: "service_role" }));
