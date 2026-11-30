#!/bin/bash
for f in *__*; do
  [ -f "$f" ] || continue
  d=$(echo "$f" | sed "s|__|/|g")
  mkdir -p "$(dirname "$d")"
  mv "$f" "$d"
done
