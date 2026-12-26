# The boot animation

`platform/image/bootanimation.zip` is what a projector shows and plays while it starts: the iris of the Lumen mark opens, then its core breathes, over one warm chord. `make.py` draws the pictures from the brand module (`../lumen_brand.py`) and `frames.py`, and synthesises the sound. There are no samples and no work of others in it.

```sh
python3 make.py bootanimation.zip     # needs numpy, Pillow and ffmpeg, which measures the loudness
python3 frames.py bootanimation.zip   # what make.py asks at its end too: does the player of Android 14 take the file?
```

The images take the file in the repository and not a new one: other versions of numpy, Pillow or ffmpeg can round a value in another way.

Own work of the project, under the licence of the repository.
