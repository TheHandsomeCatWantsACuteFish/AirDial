"""Only distribute public stream URLs. Recheck any URL changed by this filter."""
import re
from urllib.parse import urlsplit,urlunsplit,unquote_plus
import catalog

PRIVATE=re.compile(r'(?i)secret|token|session|(?:^|[._-])(?:api_?key|key|pass(?:word)?|user_?hash|uuid|'
                   r'auth|signature|accesskey|listenerid|bearer|rj-tok|rj-ttl|partnertok|tdtok|txtime)$')

def public_url(address):
    p=urlsplit(address)
    pairs=[]
    for pair in p.query.split('&'):
        key=unquote_plus(pair.partition('=')[0]).removeprefix('amp;')
        if not PRIVATE.search(key): pairs.append(pair)
    address=urlunsplit(p._replace(query='&'.join(pairs),fragment=''))
    return address if catalog.valid(address) else None
