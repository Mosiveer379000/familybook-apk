ID card samples used to identify each country's cards (Step-1, NID/BRC upload).

Layout:  id_samples/<country>/<doc>_sample_<n>.png
  bangladesh/nid_sample_1.png   (Smart/old NID template)
  bangladesh/..._sample_2.png   <- put sample image 2 here
  bangladesh/..._sample_3.png   <- put sample image 3 here

Matching rules for each country live in java/NidAutoFill.java (Country profile).
To add another country: create id_samples/<country>/ and add one Country(...) to NidAutoFill.COUNTRIES.
