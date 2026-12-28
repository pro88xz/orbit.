#!/usr/bin/env bash
# Puts Orbit's own emails on the live project. They carry a code to type in the app, not a link: the service's own links went
# to localhost:3000, and a link needs a web page and the right phone. Prints no secrets. Doesn't switch confirming on or off.
set -euo pipefail
cd "$(dirname "$0")"
api="https://api.supabase.com/v1/projects/$SUPABASE_REF/config/auth"; auth=(-H "Authorization: Bearer $SUPABASE_ACCESS_TOKEN" -H "Content-Type: application/json")
facts() { curl -fsS "$api" "${auth[@]}" | jq -c '{own_mail_sender: ((.smtp_host // "") != ""), emails_an_hour: .rate_limit_email_sent, confirming: (.mailer_autoconfirm | not), code_length: .mailer_otp_length, code_seconds: .mailer_otp_exp,
  reset_has_code: ((.mailer_templates_recovery_content // "") | contains(".Token }}")), confirm_has_code: ((.mailer_templates_confirmation_content // "") | contains(".Token }}"))}'; }
before=$(facts); echo "before: $before"
code=$(jq -n --rawfile reset reset.html --rawfile confirm confirm.html '{mailer_subjects_recovery: "{{ .Token }} is your Orbit code", mailer_templates_recovery_content: $reset,
  mailer_subjects_confirmation: "{{ .Token }} is your Orbit code", mailer_templates_confirmation_content: $confirm, mailer_otp_length: 6, mailer_otp_exp: 900}' \
  | curl -s -o /tmp/emails.json -w '%{http_code}' -X PATCH "$api" "${auth[@]}" -d @-)
[ "$code" = 200 ] || { echo "::error title=Orbit's emails were not saved (HTTP $code)::$(jq -r '.message // .error // "no reason given"' /tmp/emails.json | cut -c1-240)"; exit 1; }
after=$(facts); echo "after: $after"; echo "::notice title=Emails::$after"
jq -e '.reset_has_code and .confirm_has_code and .code_length == 6 and .code_seconds == 900' <<<"$after" >/dev/null || { echo "::error title=Orbit's emails were not saved::The service took them and kept its own."; exit 1; }
jq -e .own_mail_sender <<<"$after" >/dev/null || echo "::warning title=Emails may not arrive::There is no mail sender of its own (SMTP) on the project. The built-in one sends a few an hour, and may only reach the project's own team."
