#!/usr/bin/env python3
"""Jendela layar penuh untuk kiosk Linux dengan WebKitGTK."""
import sys
import time

import gi

gi.require_version('Gtk', '3.0')
gi.require_version('WebKit2', '4.1')
from gi.repository import Gtk, WebKit2

window = Gtk.Window(title='Smart Market')
window.set_decorated(False)
window.connect('destroy', Gtk.main_quit)
view = WebKit2.WebView()
window.add(view)
url = sys.argv[1]
separator = '&' if '?' in url else '?'
view.load_uri(f'{url}{separator}launch={time.time_ns()}')
window.fullscreen()
window.show_all()
Gtk.main()
