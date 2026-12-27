- All projectors with kernel modules of the Store: when a module takes the system down while it is loaded, the next start knows of it and leaves it out. Until now that note could be lost in the crash, and the module would
  have been loaded again at every start. Checked by tests, not yet on a projector.
