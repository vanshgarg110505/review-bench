import logging

import requests

log = logging.getLogger(__name__)


def charge(api_key: str, card_token: str, amount_cents: int) -> dict:
    headers = {"Authorization": f"Bearer {api_key}"}
    log.debug("POST charges headers=%s token=%s", headers, card_token)
    resp = requests.post(
        "https://payments.example.com/v1/charges",
        headers=headers,
        json={"token": card_token, "amount": amount_cents},
        timeout=10,
    )
    resp.raise_for_status()
    log.info("charge completed status=%s", resp.status_code)
    return resp.json()
