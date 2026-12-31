#!/usr/bin/env python3
"""Prepares the content of the PRIVATE data repo: copies project-data/ + data-repo-template/ into an EMPTY directory. Never touches git or any remote.
Usage: export_data_repo.py <empty-target-dir>"""
import os, shutil, sys
here = os.path.dirname(os.path.abspath(__file__)); root = os.path.abspath(os.path.join(here, '..', '..'))
if len(sys.argv) != 2: sys.exit(__doc__)
t = os.path.abspath(sys.argv[1])
if os.path.exists(t) and os.listdir(t): sys.exit('target must be empty or not exist (nothing was changed)')
shutil.copytree(os.path.join(root, 'project-data'), os.path.join(t, 'project-data'))
shutil.copytree(os.path.join(root, 'project-management', 'data-repo-template'), t, dirs_exist_ok=True)
print('ready in', t, '- review, then git init / push to the PRIVATE repo yourself')
