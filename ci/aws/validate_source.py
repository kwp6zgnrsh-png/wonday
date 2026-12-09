"""Validate trusted main sources before requesting an AWS identity."""
import json
import os
import re
import subprocess

PINNED = '4974c01a2c897d3490bcf97f52cdcd437e33e2b0'


def api(path):
    result = subprocess.run(['gh', 'api', path], check=True, capture_output=True)
    return json.loads(result.stdout)


def main():
    repo = 'kwp6zgnrsh-png/wonday'
    sha = os.environ['REQUESTED_SOURCE'] if os.environ['EVENT'] == 'workflow_dispatch' else os.environ['RUN_SOURCE']
    assert re.fullmatch(r'[0-9a-f]{40}', sha), 'Full commit SHA required'
    subprocess.run(['git', 'merge-base', '--is-ancestor', sha, 'HEAD'], check=True)
    if os.environ['EVENT'] != 'workflow_dispatch':
        assert api('repos/' + repo + '/git/ref/heads/main')['object']['sha'] == sha, 'Superseded main run; deploy newer commit instead'
    # Only the explicitly known running first-deployment SHA may bypass historical CI lookup.
    if sha != PINNED:
        runs = api('repos/' + repo + '/actions/workflows/ci-cd.yml/runs?event=push&head_sha=' + sha + '&per_page=100')['workflow_runs']
        matching = [r for r in runs if r['head_sha'] == sha and r['head_branch'] == 'main']
        assert matching and max(matching, key=lambda r: r['id'])['conclusion'] == 'success', 'Latest main CI must pass for this exact source'
    # The deployment recipe is from the checked-out main, even for the pinned first source.
    recipe_head = subprocess.run(['git', 'rev-parse', 'HEAD'], check=True, capture_output=True, text=True).stdout.strip()
    checks = api('repos/' + repo + '/actions/workflows/aws-config-check.yml/runs?event=push&head_sha=' + recipe_head + '&per_page=100')['workflow_runs']
    matching = [r for r in checks if r['head_sha'] == recipe_head]
    assert matching and max(matching, key=lambda r: r['id'])['conclusion'] == 'success', 'Latest deployment configuration CI must pass'
    with open(os.environ['GITHUB_ENV'], 'a') as stream:
        stream.write('SOURCE_COMMIT=' + sha + '\n')
    print('SOURCE_APPROVED:', sha)


if __name__ == '__main__':
    main()
