"""Check a single proposal and write a merged MyLife catalogue atomically."""
import argparse
import json
import os
from pathlib import Path
import re
import tempfile
from module import check, digest, encode, validate

RESERVED = {"example.habits", "example.tasks"}

def merge(previous, proposal, raw, filename):
    check(isinstance(previous,list) and isinstance(proposal,list) and len(proposal)==1, "Expected index and one proposed entry")
    entry=proposal[0]
    manifest=validate(raw)
    del manifest["hashes"]
    repo=manifest["sourceUrl"]
    check(re.fullmatch(r"https://github\.com/[A-Za-z0-9][A-Za-z0-9-]{0,38}/[A-Za-z0-9_.-]{1,100}",repo) and repo.split("/")[-1] not in (".",".."), "Invalid source repository")
    url=entry["url"]
    check(re.fullmatch(re.escape(repo)+r"/releases/download/[A-Za-z0-9_-][A-Za-z0-9._-]*/[A-Za-z0-9_-][A-Za-z0-9._-]*\.mylife",url), "Invalid release asset URL")
    check(url.rsplit("/",1)[1]==filename,"Asset filename mismatch")
    check(entry==dict(manifest,size=len(raw),sha256=digest(raw),url=url),"Proposal differs from package")
    seen=set(RESERVED)
    check(entry["id"] not in seen,"Reserved module ID")
    for row in previous:
        ident=row["id"]
        check(ident not in seen,"Duplicate or reserved module ID")
        seen.add(ident)
        if ident==entry["id"]:
            check(row["sourceUrl"]==repo,"Module belongs to another repository")
            check(row["versionCode"]<entry["versionCode"],"Version must increase")
    result=[row for row in previous if row["id"]!=entry["id"]]+[entry]
    check(len(result)<=300 and len(encode(result))<=262144,"Catalog exceeds client limits")
    return sorted(result,key=lambda row:row["id"])

def main():
    parser=argparse.ArgumentParser(description=__doc__)
    for name in ("previous","proposal","package","output"):
        parser.add_argument(name,type=Path)
    args=parser.parse_args()
    result=merge(json.loads(args.previous.read_bytes()),json.loads(args.proposal.read_bytes()),args.package.read_bytes(),args.package.name)
    with tempfile.NamedTemporaryFile(dir=args.output.parent,delete=False) as tmp:
        tmp.write(encode(result))
    os.replace(tmp.name,args.output)

if __name__=="__main__":
    main()
